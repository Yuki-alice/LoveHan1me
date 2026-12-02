use std::{collections::HashSet, net::IpAddr, time::Duration};

use base64::{Engine as _, engine::general_purpose::STANDARD};
use reqwest::{Client, Url};
use serde::Deserialize;

use crate::public_hostname;

const MAX_RESPONSE: usize = 128 * 1024;
const MAX_TTL: u64 = 300;
const DEFAULT_RESOLVERS: [&str; 3] = [
    "https://dns.alidns.com/resolve",
    "https://cloudflare-dns.com/dns-query",
    "https://dns.google/resolve",
];

pub struct Doh {
    client: Client,
    endpoints: Vec<Url>,
}

#[derive(Deserialize)]
struct Reply {
    #[serde(rename = "Status")]
    status: u16,
    #[serde(rename = "Answer", default)]
    answers: Vec<Answer>,
}

#[derive(Deserialize)]
struct Answer {
    name: String,
    #[serde(rename = "type")]
    record_type: u16,
    #[serde(rename = "TTL", default)]
    ttl: u64,
    data: String,
}

pub struct Addresses {
    pub ips: Vec<IpAddr>,
    pub ttl: Duration,
}

pub struct EchRecord {
    pub resolver: Url,
    pub config: Vec<u8>,
    pub address_host: String,
    pub ttl: Duration,
}

impl Doh {
    pub fn new(client: Client, endpoint: Option<Url>) -> Self {
        let endpoints = match endpoint {
            Some(resolver) => vec![resolver],
            None => DEFAULT_RESOLVERS
                .iter()
                .map(|url| Url::parse(url).unwrap())
                .collect(),
        };
        Self { client, endpoints }
    }

    async fn query(
        &self,
        endpoint: &Url,
        host: &str,
        kind: &str,
    ) -> Result<Vec<Answer>, &'static str> {
        let mut response = self
            .client
            .get(endpoint.clone())
            .header("accept", "application/dns-json")
            .query(&[("name", host), ("type", kind)])
            .send()
            .await
            .and_then(reqwest::Response::error_for_status)
            .map_err(|_| "DoH request failed")?;
        let mut data = Vec::new();
        while let Some(chunk) = response
            .chunk()
            .await
            .map_err(|_| "cannot read DoH response")?
        {
            if data.len() + chunk.len() > MAX_RESPONSE {
                return Err("DoH response too large");
            }
            data.extend_from_slice(&chunk);
        }
        let reply: Reply = serde_json::from_slice(&data).map_err(|_| "invalid DoH response")?;
        if reply.status != 0 {
            return Err("DNS lookup failed");
        }
        Ok(reply.answers)
    }

    pub async fn addresses(
        &self,
        host: &str,
        resolver: Option<&Url>,
    ) -> Result<Addresses, &'static str> {
        let endpoints = resolver
            .map(std::slice::from_ref)
            .unwrap_or(&self.endpoints);
        for endpoint in endpoints {
            if let Ok(addresses) = self.addresses_at(endpoint, host).await {
                return Ok(addresses);
            }
        }
        Err("no public addresses from DNS")
    }

    async fn addresses_at(&self, endpoint: &Url, host: &str) -> Result<Addresses, &'static str> {
        let (v4, v6) = tokio::join!(
            self.query(endpoint, host, "1"),
            self.query(endpoint, host, "28")
        );
        let mut ips = Vec::new();
        let mut ttl = MAX_TTL;
        for answers in [v4, v6].into_iter().flatten() {
            let owners = answer_owners(host, &answers);
            for answer in answers {
                if !matches!(answer.record_type, 1 | 28)
                    || !public_hostname(&answer.name).is_some_and(|owner| owners.contains(&owner))
                {
                    continue;
                }
                if let Ok(ip) = answer.data.parse::<IpAddr>()
                    && is_public(ip)
                    && !ips.contains(&ip)
                {
                    ips.push(ip);
                    ttl = ttl.min(answer.ttl);
                }
            }
        }
        if ips.is_empty() {
            return Err("no public addresses from DNS");
        }
        Ok(Addresses {
            ips,
            ttl: Duration::from_secs(ttl),
        })
    }

    pub async fn ech(&self, host: &str) -> Result<EchRecord, &'static str> {
        for endpoint in &self.endpoints {
            if let Ok(record) = self.ech_at(endpoint, host).await {
                return Ok(record);
            }
        }
        Err("no ECH configuration from DNS")
    }

    async fn ech_at(&self, endpoint: &Url, host: &str) -> Result<EchRecord, &'static str> {
        let mut owner = host.to_owned();
        let mut seen = HashSet::new();
        let mut ttl = MAX_TTL;
        while seen.len() < 6 && seen.insert(owner.clone()) {
            let answers = self.query(endpoint, &owner, "65").await?;
            let owners = answer_owners(&owner, &answers);
            let mut records = answers
                .iter()
                .filter(|answer| answer.record_type == 65)
                .filter_map(|answer| {
                    let name = public_hostname(&answer.name)?;
                    if !owners.contains(&name) {
                        return None;
                    }
                    let mut fields = answer.data.split_ascii_whitespace();
                    let priority = fields.next()?.parse::<u16>().ok()?;
                    let target = fields.next()?;
                    let address_host = if target == "." {
                        name
                    } else {
                        public_hostname(target)?
                    };
                    let config = fields
                        .find_map(|field| field.strip_prefix("ech="))
                        .and_then(|value| STANDARD.decode(value.trim_matches('"')).ok());
                    Some((priority, address_host, config, answer.ttl))
                })
                .collect::<Vec<_>>();
            records.sort_by_key(|record| record.0);
            if let Some((0, target, _, record_ttl)) = records.first() {
                ttl = ttl.min(*record_ttl);
                owner = target.clone();
                continue;
            }
            if let Some((_, address_host, Some(config), record_ttl)) =
                records.into_iter().find(|record| record.2.is_some())
            {
                return Ok(EchRecord {
                    resolver: endpoint.clone(),
                    config,
                    address_host,
                    ttl: Duration::from_secs(ttl.min(record_ttl)),
                });
            }
            break;
        }
        Err("no ECH configuration from DNS")
    }
}

fn answer_owners(host: &str, answers: &[Answer]) -> HashSet<String> {
    let mut current = host.to_owned();
    let mut owners = HashSet::new();
    while owners.len() < 8 && owners.insert(current.clone()) {
        let Some(next) = answers
            .iter()
            .find(|answer| {
                answer.record_type == 5 && public_hostname(&answer.name).as_ref() == Some(&current)
            })
            .and_then(|answer| public_hostname(&answer.data))
        else {
            break;
        };
        current = next;
    }
    owners
}

fn is_public(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(ip) => {
            let [a, b, c, _] = ip.octets();
            !ip.is_private()
                && !ip.is_loopback()
                && !ip.is_link_local()
                && !(a == 0 || a >= 224 || (a == 100 && (64..=127).contains(&b)))
                && !matches!(
                    (a, b, c),
                    (192, 0, 0 | 2) | (198, 18 | 19, _) | (198, 51, 100) | (203, 0, 113)
                )
        }
        IpAddr::V6(ip) => {
            let segments = ip.segments();
            segments[0] & 0xe000 == 0x2000
                && segments[..2] != [0x2001, 0x0db8]
                && segments[0] != 0x2002
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn restricts_addresses_to_public_unicast() {
        for value in [
            "127.0.0.1",
            "192.168.1.1",
            "169.254.169.254",
            "100.64.0.1",
            "198.51.100.1",
            "::1",
            "::ffff:127.0.0.1",
            "fc00::1",
            "fe80::1",
            "2001:db8::1",
        ] {
            assert!(!is_public(value.parse().unwrap()), "{value}");
        }
        for value in ["1.1.1.1", "2606:4700:4700::1111"] {
            assert!(is_public(value.parse().unwrap()), "{value}");
        }
    }

    #[test]
    fn accepts_only_members_of_the_dns_answer_chain() {
        let reply: Reply = serde_json::from_str(
            r#"{"Status":0,"Answer":[
            {"name":"example.com.","type":5,"TTL":60,"data":"service.example.net."},
            {"name":"unrelated.example.net.","type":1,"TTL":60,"data":"1.1.1.1"}
        ]}"#,
        )
        .unwrap();
        let owners = answer_owners("example.com", &reply.answers);
        assert!(owners.contains("service.example.net"));
        assert!(!owners.contains("unrelated.example.net"));
    }
}
