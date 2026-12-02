mod dns;
mod upstream;

use std::{collections::HashSet, io::BufRead, net::SocketAddr, sync::Arc, time::Duration};

use axum::{
    Router,
    body::Body,
    extract::{Request, State},
    http::{HeaderMap, Method, StatusCode, header},
    response::{IntoResponse, Response},
};
use hyper_util::rt::TokioIo;
use reqwest::Url;
use tokio::{net::TcpListener, time::timeout};
use upstream::Gateway;

const TARGET: &str = "x-ech-target";
const MAX_HEADER_SECONDS: u64 = 120;

struct Options {
    listen: SocketAddr,
    doh: Option<Url>,
    ech_hosts: HashSet<String>,
    ech_override: Option<String>,
    proxy: Option<Url>,
    timeout: Duration,
}

impl Options {
    fn parse() -> Result<Self, &'static str> {
        let mut options = Self {
            listen: "127.0.0.1:0".parse().unwrap(),
            doh: None,
            ech_hosts: HashSet::new(),
            ech_override: None,
            proxy: None,
            timeout: Duration::from_secs(15),
        };
        let mut args = std::env::args().skip(1);
        while let Some(flag) = args.next() {
            let value = args.next().ok_or("missing option value")?;
            match flag.as_str() {
                "--listen" => options.listen = value.parse().map_err(|_| "invalid bind address")?,
                "--doh" => {
                    let endpoint = Url::parse(&value).map_err(|_| "invalid DoH endpoint")?;
                    if endpoint.scheme() != "https"
                        || endpoint.host_str().is_none()
                        || !endpoint.username().is_empty()
                        || endpoint.password().is_some()
                        || endpoint.fragment().is_some()
                    {
                        return Err(
                            "DoH endpoint must be an HTTPS URL without credentials or a fragment",
                        );
                    }
                    options.doh = Some(endpoint);
                }
                "--cf-hosts" => {
                    for name in value
                        .split(',')
                        .map(str::trim)
                        .filter(|name| !name.is_empty())
                    {
                        options
                            .ech_hosts
                            .insert(public_hostname(name).ok_or("invalid ECH host")?);
                    }
                }
                "--ech-b64" => options.ech_override = Some(value),
                "--upstream-proxy" => {
                    options.proxy = Some(Url::parse(&value).map_err(|_| "invalid upstream proxy")?);
                }
                "--timeout" => {
                    let seconds: u64 = value
                        .strip_suffix('s')
                        .ok_or("invalid timeout")?
                        .parse()
                        .map_err(|_| "invalid timeout")?;
                    if !(1..=MAX_HEADER_SECONDS).contains(&seconds) {
                        return Err("timeout is out of range");
                    }
                    options.timeout = Duration::from_secs(seconds);
                }
                _ => return Err("unknown option"),
            }
        }
        if options.listen.ip() != std::net::Ipv4Addr::LOCALHOST {
            return Err("gateway must bind to 127.0.0.1");
        }
        Ok(options)
    }
}

fn public_hostname(raw: &str) -> Option<String> {
    let host = raw.trim_end_matches('.').to_ascii_lowercase();
    let (_, suffix) = host.rsplit_once('.')?;
    if host.len() > 253
        || matches!(
            suffix,
            "local" | "localhost" | "internal" | "invalid" | "test" | "onion" | "arpa"
        )
        || !suffix.bytes().any(|byte| byte.is_ascii_alphabetic())
        || !host.split('.').all(|label| {
            !label.is_empty()
                && label.len() <= 63
                && label.as_bytes()[0].is_ascii_alphanumeric()
                && label.as_bytes()[label.len() - 1].is_ascii_alphanumeric()
                && label
                    .bytes()
                    .all(|byte| byte.is_ascii_alphanumeric() || byte == b'-')
        })
    {
        return None;
    }
    Some(host)
}

#[tokio::main]
async fn main() -> std::process::ExitCode {
    match run().await {
        Ok(()) => std::process::ExitCode::SUCCESS,
        Err(reason) => {
            eprintln!("echgate: startup: {reason}");
            std::process::ExitCode::FAILURE
        }
    }
}

async fn run() -> Result<(), &'static str> {
    let options = Options::parse()?;
    let listener = TcpListener::bind(options.listen)
        .await
        .map_err(|_| "bind failed")?;
    let address = listener
        .local_addr()
        .map_err(|_| "cannot read listener address")?;
    let state = Arc::new(Gateway::new(options)?);
    let app = Router::new().fallback(handle).with_state(state);

    let (stopped, stop) = tokio::sync::oneshot::channel();
    std::thread::spawn(move || {
        let _ = std::io::stdin().lock().fill_buf();
        let _ = stopped.send(());
    });
    println!("LISTENING {address}");
    tokio::select! {
        result = axum::serve(listener, app) => result.map_err(|_| "listener failed"),
        _ = stop => Ok(()),
    }
}

async fn handle(State(gateway): State<Arc<Gateway>>, mut request: Request) -> Response {
    if request.method() == Method::CONNECT {
        let Some(host) = request.uri().authority().and_then(|authority| {
            (authority.port_u16() == Some(443))
                .then(|| public_hostname(authority.host()))
                .flatten()
        }) else {
            return error(StatusCode::BAD_REQUEST, "invalid CONNECT target");
        };
        return match timeout(gateway.timeout, gateway.connect(&host)).await {
            Ok(Ok(mut remote)) => {
                let upgrade = hyper::upgrade::on(&mut request);
                tokio::spawn(async move {
                    if let Ok(stream) = upgrade.await {
                        let _ =
                            tokio::io::copy_bidirectional(&mut TokioIo::new(stream), &mut remote)
                                .await;
                    }
                });
                StatusCode::OK.into_response()
            }
            Ok(Err(reason)) => upstream_error(&host, StatusCode::BAD_GATEWAY, reason),
            Err(_) => upstream_error(&host, StatusCode::GATEWAY_TIMEOUT, "connection timed out"),
        };
    }

    if request.uri().authority().is_some() {
        return error(StatusCode::BAD_REQUEST, "expected an origin-form request");
    }
    let mut targets = request.headers().get_all(TARGET).iter();
    let Some(host) = targets
        .next()
        .and_then(|target| target.to_str().ok())
        .and_then(public_hostname)
    else {
        return error(StatusCode::BAD_REQUEST, "invalid target host");
    };
    if targets.next().is_some() {
        return error(StatusCode::BAD_REQUEST, "duplicate target host");
    }

    match timeout(gateway.timeout, forward(&gateway, &host, request)).await {
        Ok(Ok(response)) => response,
        Ok(Err(reason)) => upstream_error(&host, StatusCode::BAD_GATEWAY, reason),
        Err(_) => upstream_error(&host, StatusCode::GATEWAY_TIMEOUT, "request timed out"),
    }
}

async fn forward(
    gateway: &Gateway,
    host: &str,
    request: Request,
) -> Result<Response, &'static str> {
    let client = gateway.client_for(host).await?;
    let (parts, body) = request.into_parts();
    let path = parts.uri.path_and_query().map_or("/", |path| path.as_str());
    if !path.starts_with('/') {
        return Err("invalid target path");
    }
    let url = Url::parse(&format!("https://{host}{path}")).map_err(|_| "invalid target URL")?;
    let mut request_headers = parts.headers;
    strip_hop_headers(&mut request_headers);
    request_headers.remove(TARGET);
    request_headers.remove(header::HOST);
    let has_body =
        request_headers.contains_key(header::CONTENT_LENGTH) || !http_body_is_empty(&body);
    let mut outgoing = client.request(parts.method, url).headers(request_headers);
    if has_body {
        outgoing = outgoing.body(reqwest::Body::wrap_stream(body.into_data_stream()));
    }
    let response = match outgoing.send().await {
        Ok(response) => response,
        Err(failure) => {
            if failure.is_connect() {
                gateway.invalidate(host).await;
                return Err("TLS or TCP connection failed");
            }
            return Err("request failed");
        }
    };
    let mut headers = response.headers().clone();
    strip_hop_headers(&mut headers);
    let mut forwarded = (
        response.status(),
        Body::from_stream(response.bytes_stream()),
    )
        .into_response();
    *forwarded.headers_mut() = headers;
    Ok(forwarded)
}

fn http_body_is_empty(body: &Body) -> bool {
    use hyper::body::Body as _;
    body.is_end_stream()
}

fn strip_hop_headers(headers: &mut HeaderMap) {
    let nominated: Vec<_> = headers
        .get_all(header::CONNECTION)
        .iter()
        .filter_map(|value| value.to_str().ok())
        .flat_map(|value| value.split(','))
        .filter_map(|name| header::HeaderName::from_bytes(name.trim().as_bytes()).ok())
        .collect();
    for name in nominated {
        headers.remove(name);
    }
    for name in [
        "connection",
        "keep-alive",
        "proxy-connection",
        "proxy-authenticate",
        "proxy-authorization",
        "te",
        "trailer",
        "transfer-encoding",
        "upgrade",
    ] {
        headers.remove(name);
    }
}

fn upstream_error(host: &str, status: StatusCode, reason: &str) -> Response {
    eprintln!("echgate: upstream error for {host}: {reason}");
    error(status, "upstream unavailable")
}

fn error(status: StatusCode, message: &str) -> Response {
    (status, format!("echgate: {message}\n")).into_response()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn target_must_be_a_domain_without_scheme_port_or_credentials() {
        assert_eq!(
            public_hostname("Example.COM.").as_deref(),
            Some("example.com")
        );
        for target in [
            "https://example.com",
            "example.com:443",
            "example.com@evil.com",
            "127.0.0.1",
            "localhost",
            "cache.local",
            "::1",
            "example.com/path",
        ] {
            assert!(public_hostname(target).is_none(), "{target}");
        }
    }

    #[test]
    fn strips_connection_nominated_headers_without_dropping_range() {
        let mut headers = HeaderMap::new();
        headers.append(header::CONNECTION, "Keep-Alive, X-Hop".parse().unwrap());
        headers.append(header::CONNECTION, "X-Other".parse().unwrap());
        headers.insert("x-hop", "drop".parse().unwrap());
        headers.insert("x-other", "drop".parse().unwrap());
        headers.insert(header::RANGE, "bytes=3-7".parse().unwrap());
        strip_hop_headers(&mut headers);
        assert_eq!(headers.len(), 1);
        assert_eq!(headers[header::RANGE], "bytes=3-7");
    }
}
