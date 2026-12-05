//! Proxy configuration and credential redaction for HTTP, HTTPS, and SOCKS5 transfers.

use reqwest::{Proxy, Url};
use std::fmt;

/// Supported proxy transport schemes.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum ProxyScheme {
    Http,
    Https,
    Socks5,
    Socks5h,
}

impl ProxyScheme {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Http => "http",
            Self::Https => "https",
            Self::Socks5 => "socks5",
            Self::Socks5h => "socks5h",
        }
    }

    pub fn parse(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "http" => Some(Self::Http),
            "https" => Some(Self::Https),
            "socks5" => Some(Self::Socks5),
            "socks5h" => Some(Self::Socks5h),
            _ => None,
        }
    }
}

/// Custom proxy configuration applied to reqwest probes and download workers.
#[derive(Clone, PartialEq, Eq)]
pub struct ProxyConfig {
    pub scheme: ProxyScheme,
    pub host: String,
    pub port: u16,
    pub username: Option<String>,
    pub password: Option<String>,
}

impl fmt::Debug for ProxyConfig {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ProxyConfig")
            .field("scheme", &self.scheme)
            .field("host", &self.host)
            .field("port", &self.port)
            .field(
                "username",
                &self.username.as_ref().map(|u| if u.is_empty() { "" } else { "***" }),
            )
            .field("password", &self.password.as_ref().map(|_| "[REDACTED]"))
            .finish()
    }
}

impl ProxyConfig {
    pub fn http(host: impl Into<String>, port: u16) -> Self {
        Self {
            scheme: ProxyScheme::Http,
            host: host.into(),
            port,
            username: None,
            password: None,
        }
    }

    pub fn https(host: impl Into<String>, port: u16) -> Self {
        Self {
            scheme: ProxyScheme::Https,
            host: host.into(),
            port,
            username: None,
            password: None,
        }
    }

    pub fn socks5(host: impl Into<String>, port: u16) -> Self {
        Self {
            scheme: ProxyScheme::Socks5,
            host: host.into(),
            port,
            username: None,
            password: None,
        }
    }

    pub fn socks5h(host: impl Into<String>, port: u16) -> Self {
        Self {
            scheme: ProxyScheme::Socks5h,
            host: host.into(),
            port,
            username: None,
            password: None,
        }
    }

    pub fn with_auth(
        mut self,
        username: impl Into<String>,
        password: impl Into<String>,
    ) -> Self {
        self.username = Some(username.into());
        self.password = Some(password.into());
        self
    }

    /// Parse a proxy configuration from a URI string such as `http://user:pass@127.0.0.1:8080`
    /// or `socks5://127.0.0.1:1080`.
    pub fn from_url(raw: &str) -> Result<Self, String> {
        let parsed = Url::parse(raw.trim()).map_err(|e| format!("Invalid proxy URL: {e}"))?;
        let scheme = ProxyScheme::parse(parsed.scheme())
            .ok_or_else(|| format!("Unsupported proxy scheme '{}'", parsed.scheme()))?;
        let host = parsed
            .host_str()
            .filter(|h| !h.is_empty())
            .ok_or_else(|| "Proxy host cannot be empty".to_string())?
            .to_string();
        let port = parsed
            .port()
            .ok_or_else(|| "Proxy port is required".to_string())?;
        if port == 0 {
            return Err("Proxy port must be between 1 and 65535".to_string());
        }
        let username = (!parsed.username().is_empty()).then(|| parsed.username().to_string());
        let password = parsed.password().map(|p| p.to_string());
        Ok(Self {
            scheme,
            host,
            port,
            username,
            password,
        })
    }

    /// Validate proxy host and port bounds before building reqwest clients.
    pub fn validate(&self) -> Result<(), String> {
        let trimmed = self.host.trim();
        if trimmed.is_empty() {
            return Err("Proxy host cannot be empty".to_string());
        }
        if trimmed.chars().any(char::is_whitespace) {
            return Err("Proxy host must not contain whitespace".to_string());
        }
        if self.port == 0 {
            return Err("Proxy port must be between 1 and 65535".to_string());
        }
        if self.password.as_ref().is_some_and(|p| !p.is_empty())
            && self.username.as_deref().unwrap_or("").trim().is_empty()
        {
            return Err("Proxy username is required when a password is set".to_string());
        }
        Ok(())
    }

    /// Safe human-readable representation with credentials redacted.
    pub fn redacted_display(&self) -> String {
        let clean_host = self.host.trim();
        let formatted_host = if clean_host.contains(':') && !clean_host.starts_with('[') {
            format!("[{clean_host}]")
        } else {
            clean_host.to_string()
        };
        let has_auth = self
            .username
            .as_deref()
            .is_some_and(|u| !u.trim().is_empty());
        if has_auth {
            format!("{}://***@{}:{}", self.scheme.as_str(), formatted_host, self.port)
        } else {
            format!("{}://{}:{}", self.scheme.as_str(), formatted_host, self.port)
        }
    }

    /// Convert into a `reqwest::Proxy` routing all HTTP and HTTPS traffic.
    pub fn to_reqwest_proxy(&self) -> Result<Proxy, String> {
        self.validate()?;
        let clean_host = self.host.trim();
        let formatted_host = if clean_host.contains(':') && !clean_host.starts_with('[') {
            format!("[{clean_host}]")
        } else {
            clean_host.to_string()
        };

        let user = self.username.as_deref().map(str::trim).filter(|u| !u.is_empty());
        let pass = self.password.as_deref().unwrap_or("");

        match self.scheme {
            ProxyScheme::Http | ProxyScheme::Https => {
                let endpoint = format!("{}://{}:{}", self.scheme.as_str(), formatted_host, self.port);
                let proxy = Proxy::all(&endpoint)
                    .map_err(|e| format!("Invalid HTTP proxy '{}': {e}", self.redacted_display()))?;
                Ok(if let Some(u) = user {
                    proxy.basic_auth(u, pass)
                } else {
                    proxy
                })
            }
            ProxyScheme::Socks5 | ProxyScheme::Socks5h => {
                let base = format!("{}://{}:{}", self.scheme.as_str(), formatted_host, self.port);
                let mut url = Url::parse(&base)
                    .map_err(|e| format!("Invalid SOCKS5 proxy '{}': {e}", self.redacted_display()))?;
                if let Some(u) = user {
                    url.set_username(u)
                        .map_err(|_| "Invalid SOCKS5 proxy username".to_string())?;
                    url.set_password(Some(pass))
                        .map_err(|_| "Invalid SOCKS5 proxy password".to_string())?;
                }
                Proxy::all(url)
                    .map_err(|e| format!("Invalid SOCKS5 proxy '{}': {e}", self.redacted_display()))
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn debug_and_redacted_display_hide_credentials() {
        let cfg = ProxyConfig::http("10.0.0.2", 8080).with_auth("alice", "super_secret_pw");
        let dbg = format!("{cfg:?}");
        assert!(!dbg.contains("alice"));
        assert!(!dbg.contains("super_secret_pw"));
        assert!(dbg.contains("[REDACTED]"));

        let shown = cfg.redacted_display();
        assert_eq!(shown, "http://***@10.0.0.2:8080");
        assert!(!shown.contains("alice"));
        assert!(!shown.contains("super_secret_pw"));
    }

    #[test]
    fn validates_and_builds_http_and_socks5_proxies() {
        assert!(ProxyConfig::http("", 8080).validate().is_err());
        assert!(ProxyConfig::http("127.0.0.1", 0).validate().is_err());

        let http = ProxyConfig::http("127.0.0.1", 8080).with_auth("u", "p");
        assert!(http.to_reqwest_proxy().is_ok());

        let socks = ProxyConfig::socks5("127.0.0.1", 1080).with_auth("u", "p");
        assert!(socks.to_reqwest_proxy().is_ok());

        let parsed = ProxyConfig::from_url("socks5h://bob:pwd@127.0.0.1:9050").unwrap();
        assert_eq!(parsed.scheme, ProxyScheme::Socks5h);
        assert_eq!(parsed.host, "127.0.0.1");
        assert_eq!(parsed.port, 9050);
        assert_eq!(parsed.username.as_deref(), Some("bob"));
        assert_eq!(parsed.password.as_deref(), Some("pwd"));
    }
}
