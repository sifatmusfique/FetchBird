//! Custom DNS resolver enforcing network destination policies at connection time.
//!
//! Intercepts all DNS queries initiated by Reqwest (including initial requests,
//! connection reuse checks, and redirect follow-ups). Protects against DNS rebinding
//! and SSRF attempts to access private LAN or loopback IP ranges.

use reqwest::dns::{Addrs, Name, Resolve, Resolving};
use std::net::SocketAddr;

use crate::probe::is_restricted_ip;
use crate::types::NetworkDestinationPolicy;

/// Policy-aware DNS resolver for Reqwest clients.
#[derive(Debug, Clone)]
pub struct PolicyAwareResolver {
    policy: NetworkDestinationPolicy,
}

impl PolicyAwareResolver {
    /// Create a new resolver enforcing the given destination policy.
    pub fn new(policy: NetworkDestinationPolicy) -> Self {
        Self { policy }
    }

    /// Return the active policy.
    pub fn policy(&self) -> NetworkDestinationPolicy {
        self.policy
    }
}

impl Resolve for PolicyAwareResolver {
    fn resolve(&self, name: Name) -> Resolving {
        let policy = self.policy;
        let host = name.as_str().to_string();

        Box::pin(async move {
            let addr_str = format!("{host}:0");

            if policy == NetworkDestinationPolicy::AllowAll {
                let addrs: Vec<SocketAddr> = tokio::net::lookup_host(&addr_str)
                    .await
                    .map_err(|e| Box::new(e) as Box<dyn std::error::Error + Send + Sync>)?
                    .collect();
                let boxed: Addrs = Box::new(addrs.into_iter());
                return Ok(boxed);
            }

            // RestrictPrivateNetworks policy
            let host_lower = host.to_ascii_lowercase();
            if host_lower == "localhost"
                || host_lower.ends_with(".localhost")
                || host_lower.ends_with(".local")
                || host_lower.ends_with(".internal")
            {
                return Err(format!(
                    "Destination hostname '{host}' is blocked by RestrictPrivateNetworks policy"
                )
                .into());
            }

            let addrs = tokio::net::lookup_host(&addr_str)
                .await
                .map_err(|e| Box::new(e) as Box<dyn std::error::Error + Send + Sync>)?;

            let mut safe_addrs: Vec<SocketAddr> = Vec::new();
            for socket_addr in addrs {
                let ip = socket_addr.ip();
                if is_restricted_ip(&ip) {
                    return Err(format!(
                        "Destination IP '{ip}' for host '{host}' is blocked by RestrictPrivateNetworks policy"
                    )
                    .into());
                }
                safe_addrs.push(socket_addr);
            }

            if safe_addrs.is_empty() {
                return Err(format!("No IP addresses resolved for host '{host}'").into());
            }

            let boxed: Addrs = Box::new(safe_addrs.into_iter());
            Ok(boxed)
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::net::Ipv4Addr;
    use std::str::FromStr;

    #[tokio::test]
    async fn test_resolver_allow_all_resolves_localhost() {
        let resolver = PolicyAwareResolver::new(NetworkDestinationPolicy::AllowAll);
        let name = Name::from_str("127.0.0.1").unwrap();
        let res = resolver.resolve(name).await;
        assert!(res.is_ok());
        let addrs: Vec<_> = res.unwrap().collect();
        assert_eq!(addrs[0].ip(), std::net::IpAddr::V4(Ipv4Addr::LOCALHOST));
    }

    #[tokio::test]
    async fn test_resolver_restrict_blocks_localhost_and_private_ip() {
        let resolver = PolicyAwareResolver::new(NetworkDestinationPolicy::RestrictPrivateNetworks);

        // Hostname localhost blocked
        let name_lh = Name::from_str("localhost").unwrap();
        assert!(resolver.resolve(name_lh).await.is_err());

        // Literal 127.0.0.1 blocked
        let name_ip = Name::from_str("127.0.0.1").unwrap();
        assert!(resolver.resolve(name_ip).await.is_err());

        // Private 192.168.1.1 blocked
        let name_priv = Name::from_str("192.168.1.1").unwrap();
        assert!(resolver.resolve(name_priv).await.is_err());
    }
}
