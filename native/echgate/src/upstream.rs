use std::{
    collections::{HashMap, HashSet},
    net::SocketAddr,
    sync::Arc,
    time::{Duration, Instant},
};

use base64::{Engine as _, engine::general_purpose::STANDARD};
use hyper::{Method, Request, header};
use hyper_util::rt::TokioIo;
use percent_encoding::percent_decode_str;
use reqwest::{Client, ClientBuilder, Proxy, Url};
use rustls::{
    ClientConfig, RootCertStore,
    client::{EchConfig, EchMode},
    crypto::aws_lc_rs::{default_provider, hpke::ALL_SUPPORTED_SUITES},
    pki_types::EchConfigListBytes,
};
use tokio::{
    io::{AsyncRead, AsyncWrite},
    net::TcpStream,
    sync::Mutex,
};
use tokio_socks::tcp::Socks5Stream;

use crate::{Options, dns::Doh};

pub struct Gateway {
    pub timeout: Duration,
    doh: Doh,
    ech_hosts: HashSet<String>,
    ech_override: Option<EchConfig>,
    roots: RootCertStore,
    proxy: Option<ProxyConfig>,
    clients: Mutex<HashMap<String, (Instant, Client)>>,
}

pub trait Tunnel: AsyncRead + AsyncWrite + Unpin + Send {}
impl<T: AsyncRead + AsyncWrite + Unpin + Send> Tunnel for T {}

impl Gateway {
    pub fn new(options: Options) -> Result<Self, &'static str> {
        let _ = default_provider().install_default();
        let mut roots = RootCertStore::empty();
        roots.add_parsable_certificates(rustls_native_certs::load_native_certs().certs);
        if roots.is_empty() {
            return Err("no trusted TLS roots");
        }

        let proxy = options.proxy.map(ProxyConfig::new).transpose()?;
        let doh_client = with_proxy(client_builder(options.timeout), proxy.as_ref(), true)?
            .timeout(Duration::from_secs(3))
            .build()
            .map_err(|_| "cannot initialize DoH client")?;
        let ech_override = options
            .ech_override
            .and_then(|value| STANDARD.decode(value).ok())
            .and_then(|config| ech_config(config).ok());
        Ok(Self {
            timeout: options.timeout,
            doh: Doh::new(doh_client, options.doh),
            ech_hosts: options.ech_hosts,
            ech_override,
            roots,
            proxy,
            clients: Mutex::new(HashMap::new()),
        })
    }

    pub async fn client_for(&self, host: &str) -> Result<Client, &'static str> {
        if let Some((expires, client)) = self.clients.lock().await.get(host)
            && *expires > Instant::now()
        {
            return Ok(client.clone());
        }

        let builder = with_proxy(client_builder(self.timeout), self.proxy.as_ref(), false)?;
        let (builder, address_host, resolver, ech_ttl) = if self.proxy.is_none()
            && self.ech_hosts.contains(host)
        {
            let (config, address_host, resolver, ttl) = if let Some(config) = &self.ech_override {
                (
                    config.clone(),
                    host.to_owned(),
                    None,
                    Duration::from_secs(300),
                )
            } else {
                let record = self.doh.ech(host).await?;
                (
                    ech_config(record.config)?,
                    record.address_host,
                    Some(record.resolver),
                    record.ttl,
                )
            };
            let mut tls = ClientConfig::builder_with_provider(Arc::new(default_provider()))
                .with_ech(EchMode::Enable(config))
                .map_err(|_| "cannot enable ECH")?
                .with_root_certificates(self.roots.clone())
                .with_no_client_auth();
            tls.alpn_protocols = vec![b"h2".to_vec(), b"http/1.1".to_vec()];
            (
                builder.use_preconfigured_tls(tls),
                address_host,
                resolver,
                ttl,
            )
        } else {
            (builder, host.to_owned(), None, Duration::from_secs(300))
        };

        let addresses = self.doh.addresses(&address_host, resolver.as_ref()).await?;
        let ttl = ech_ttl.min(addresses.ttl);
        let sockets: Vec<_> = addresses
            .ips
            .into_iter()
            .map(|ip| SocketAddr::new(ip, 443))
            .collect();
        let client = builder
            .resolve_to_addrs(host, &sockets)
            .build()
            .map_err(|_| "cannot initialize site client")?;

        let mut clients = self.clients.lock().await;
        let now = Instant::now();
        clients.retain(|_, (expires, _)| *expires > now);
        if clients.len() >= 128 {
            clients.clear();
        }
        clients.insert(host.to_owned(), (now + ttl, client.clone()));
        Ok(client)
    }

    pub async fn invalidate(&self, host: &str) {
        self.clients.lock().await.remove(host);
    }

    pub async fn connect(&self, host: &str) -> Result<Box<dyn Tunnel>, &'static str> {
        let addresses = self.doh.addresses(host, None).await?;
        let sockets: Vec<_> = addresses
            .ips
            .into_iter()
            .map(|ip| SocketAddr::new(ip, 443))
            .collect();
        match &self.proxy {
            Some(proxy) => proxy.connect(sockets[0]).await,
            None => TcpStream::connect(sockets.as_slice())
                .await
                .map(|stream| Box::new(stream) as Box<dyn Tunnel>)
                .map_err(|_| "TCP connection failed"),
        }
    }
}

fn ech_config(config: Vec<u8>) -> Result<EchConfig, &'static str> {
    EchConfig::new(EchConfigListBytes::from(config), ALL_SUPPORTED_SUITES)
        .map_err(|_| "unsupported ECH configuration")
}

fn client_builder(timeout: Duration) -> ClientBuilder {
    Client::builder()
        .no_proxy()
        .redirect(reqwest::redirect::Policy::none())
        .retry(reqwest::retry::never())
        .referer(false)
        .https_only(true)
        .connect_timeout(timeout.min(Duration::from_secs(5)))
        .read_timeout(timeout)
}

fn with_proxy(
    builder: ClientBuilder,
    proxy: Option<&ProxyConfig>,
    resolve_via_proxy: bool,
) -> Result<ClientBuilder, &'static str> {
    let Some(proxy) = proxy else {
        return Ok(builder);
    };
    let mut url = proxy.url.clone();
    // Let SOCKS resolve the DoH bootstrap host. Site requests can use the
    // addresses already resolved through DoH.
    if resolve_via_proxy && url.scheme() == "socks5" {
        url.set_scheme("socks5h")
            .map_err(|_| "invalid upstream proxy scheme")?;
    }
    Ok(builder.proxy(Proxy::all(url).map_err(|_| "invalid upstream proxy")?))
}

struct ProxyConfig {
    url: Url,
    host: String,
    port: u16,
    credentials: Option<(String, String)>,
}

impl ProxyConfig {
    fn new(url: Url) -> Result<Self, &'static str> {
        let default_port = match url.scheme() {
            "http" => 80,
            "socks5" | "socks5h" => 1080,
            _ => return Err("unsupported upstream proxy scheme"),
        };
        if !matches!(url.path(), "" | "/") || url.query().is_some() || url.fragment().is_some() {
            return Err("invalid upstream proxy URL");
        }
        let host = url
            .host_str()
            .ok_or("missing upstream proxy host")?
            .trim_start_matches('[')
            .trim_end_matches(']')
            .to_owned();
        let port = url.port().unwrap_or(default_port);
        let credentials = if !url.username().is_empty() || url.password().is_some() {
            Some((
                percent_decode_str(url.username())
                    .decode_utf8()
                    .map_err(|_| "invalid proxy username")?
                    .into_owned(),
                percent_decode_str(url.password().unwrap_or_default())
                    .decode_utf8()
                    .map_err(|_| "invalid proxy password")?
                    .into_owned(),
            ))
        } else {
            None
        };
        Ok(Self {
            url,
            host,
            port,
            credentials,
        })
    }

    async fn connect(&self, target: SocketAddr) -> Result<Box<dyn Tunnel>, &'static str> {
        let proxy = (self.host.as_str(), self.port);
        if self.url.scheme() != "http" {
            let stream = match &self.credentials {
                Some((username, password)) => {
                    Socks5Stream::connect_with_password(proxy, target, username, password).await
                }
                None => Socks5Stream::connect(proxy, target).await,
            }
            .map_err(|_| "SOCKS5 connection failed")?;
            return Ok(Box::new(stream));
        }

        let stream = TcpStream::connect(proxy)
            .await
            .map_err(|_| "proxy connection failed")?;
        let (mut sender, connection) = hyper::client::conn::http1::handshake(TokioIo::new(stream))
            .await
            .map_err(|_| "proxy handshake failed")?;
        tokio::spawn(async move {
            let _ = connection.with_upgrades().await;
        });
        let authority = target.to_string();
        let mut request = Request::builder()
            .method(Method::CONNECT)
            .uri(&authority)
            .header(header::HOST, &authority);
        if let Some((username, password)) = &self.credentials {
            let encoded = STANDARD.encode(format!("{username}:{password}"));
            request = request.header(header::PROXY_AUTHORIZATION, format!("Basic {encoded}"));
        }
        let mut response = sender
            .send_request(
                request
                    .body(axum::body::Body::empty())
                    .map_err(|_| "invalid proxy request")?,
            )
            .await
            .map_err(|_| "proxy request failed")?;
        if !response.status().is_success() {
            return Err("upstream proxy rejected CONNECT");
        }
        let stream = hyper::upgrade::on(&mut response)
            .await
            .map_err(|_| "proxy upgrade failed")?;
        Ok(Box::new(TokioIo::new(stream)))
    }
}
