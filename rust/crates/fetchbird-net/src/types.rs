//! Data models, metadata structures, and options for HTTP probing.

use crate::proxy::ProxyConfig;
use reqwest::header::HeaderMap;
use std::time::Duration;

/// Level of byte-range support provided by the remote HTTP server.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub enum RangeSupport {
    /// Server verified to support range requests by returning HTTP 206 Partial Content
    /// with a valid Content-Range header matching the requested range.
    Verified,
    /// Server advertised `Accept-Ranges: bytes` during HEAD, but a ranged GET was not performed.
    AdvertisedOnly,
    /// Server does not support ranges (ignored `Range` header and sent HTTP 200, or returned error).
    Unsupported,
    /// Range support could not be determined.
    #[default]
    Unknown,
}

/// Policy governing permissible network destinations for HTTP requests and redirects.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub enum NetworkDestinationPolicy {
    /// Allow requests to any network destination, including local area networks (LAN),
    /// private IP spaces (RFC 1918 / RFC 4193), and loopback addresses.
    ///
    /// This is the default policy for FetchBird, as Android users frequently download
    /// files from local NAS devices, media servers, and router endpoints.
    #[default]
    AllowAll,

    /// Restrict requests to public internet destinations only.
    ///
    /// Blocks loopback (127.0.0.0/8, ::1), private LAN (10.0.0.0/8, 172.16.0.0/12,
    /// 192.168.0.0/16, fc00::/7), link-local (169.254.0.0/16, fe80::/10),
    /// documentation IPs, and unspecified/broadcast addresses on both initial requests
    /// and redirect hops.
    RestrictPrivateNetworks,
}

/// Parsed HTTP ETag validator.
///
/// Under RFC 9110 Â§13.1.2:
/// - A strong entity tag can be used in any validator context, including byte-range requests
///   (`If-Range`) and cache validation (`If-Match`, `If-None-Match`).
/// - A weak entity tag (prefixed with `W/`) indicates that the representation is semantically
///   equivalent but NOT byte-for-byte identical. Weak entity tags MUST NOT be used in
///   an `If-Range` header for partial (206) range requests.
#[derive(Debug, Clone, PartialEq, Eq, Hash)]
pub struct EtagInfo {
    /// Raw unparsed header value (e.g. `W/"686897696a7c876b7e"` or `"686897696a7c876b7e"`).
    pub raw: String,
    /// Extracted entity tag value without surrounding quotes or `W/` prefix.
    pub value: String,
    /// Indicates whether the tag is a weak validator (prefixed with `W/`).
    /// Weak ETags MUST NOT be used for byte-range resume requests per RFC 9110 Â§13.1.2.
    pub is_weak: bool,
}

impl EtagInfo {
    /// Parse a raw ETag header string.
    pub fn parse(raw: &str) -> Option<Self> {
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            return None;
        }

        let is_weak = trimmed.starts_with("W/") || trimmed.starts_with("w/");
        let after_prefix = if is_weak { &trimmed[2..] } else { trimmed }.trim();

        // Strip surrounding quotes if present
        let value = if after_prefix.starts_with('"')
            && after_prefix.ends_with('"')
            && after_prefix.len() >= 2
        {
            &after_prefix[1..after_prefix.len() - 1]
        } else {
            after_prefix
        };

        if value.is_empty() {
            return None;
        }

        Some(Self {
            raw: trimmed.to_string(),
            value: value.to_string(),
            is_weak,
        })
    }

    /// Check whether this ETag is a strong validator eligible for use with `If-Range`
    /// or byte-range resume requests per RFC 9110 Â§13.1.2.
    ///
    /// Weak ETags (prefixed with `W/`) represent semantic equivalence rather than
    /// byte-for-byte octet identity and MUST NOT be used with `If-Range`.
    pub fn can_use_with_if_range(&self) -> bool {
        !self.is_weak
    }

    /// Format this ETag for use in an `If-Range` or `If-Match` header.
    /// Returns `Some("\"value\"")` if strong, or `None` if weak.
    pub fn to_if_range_header(&self) -> Option<String> {
        if self.can_use_with_if_range() {
            Some(format!("\"{}\"", self.value))
        } else {
            None
        }
    }
}

/// Structured metadata collected by probing a remote HTTP resource.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct HttpMetadata {
    /// The final resolved URL after following redirects.
    pub final_url: String,
    /// Total entity size in bytes, if advertised and known.
    pub content_length: Option<u64>,
    /// Content MIME type (from `Content-Type` header).
    pub content_type: Option<String>,
    /// Suggested file name extracted from `Content-Disposition` or URL path.
    pub suggested_filename: Option<String>,
    /// Parsed ETag validator, if provided.
    pub etag: Option<EtagInfo>,
    /// Raw `Last-Modified` header string, if provided.
    pub last_modified: Option<String>,
    /// Verified byte-range support capability of the server.
    pub range_support: RangeSupport,
    /// HTTP status code from the final probe response.
    pub status_code: u16,
    /// Number of HTTP redirects followed during probing.
    pub redirect_count: usize,
}

impl HttpMetadata {
    /// Helper to test if byte-range resume/parallelism is verified and supported.
    pub fn supports_ranges(&self) -> bool {
        matches!(self.range_support, RangeSupport::Verified)
    }

    /// Determine the appropriate validator string for an `If-Range` header
    /// per RFC 9110 Â§13.1.2.
    ///
    /// Priority order:
    /// 1. Strong ETag: returns quoted `Some("\"<etag>\"")`.
    /// 2. Last-Modified: returns raw HTTP-date string `Some("<timestamp>")` if no ETag is available.
    /// 3. None: if only a weak ETag or no validators exist.
    pub fn if_range_validator(&self) -> Option<String> {
        if let Some(ref etag) = self.etag {
            if let Some(header) = etag.to_if_range_header() {
                return Some(header);
            }
        }
        self.last_modified.clone()
    }

    /// Check if this resource can be safely resumed in future download sessions.
    /// Requires verified range support and an admissible strong validator.
    pub fn can_safely_resume(&self) -> bool {
        self.supports_ranges() && self.if_range_validator().is_some()
    }
}

/// Backwards-compatible alias for earlier Phase 1 scaffolding.
pub type ProbeResult = HttpMetadata;

/// Configurable options controlling HTTP metadata probe execution.
#[derive(Debug, Clone)]
pub struct ProbeOptions {
    /// TCP connection timeout. Default: 10 seconds.
    pub connect_timeout: Duration,
    /// Overall request timeout. Default: 30 seconds.
    pub request_timeout: Duration,
    /// Maximum number of HTTP redirects to follow before failing. Default: 10.
    pub max_redirects: usize,
    /// User-Agent header value sent on probe requests.
    pub user_agent: String,
    /// If true, performs a bounded `GET Range: bytes=1-1` (or `0-0`) probe to actively verify range support.
    /// Default: true.
    pub verify_ranges: bool,
    /// Network destination policy for IP and host validation. Default: `AllowAll`.
    pub destination_policy: NetworkDestinationPolicy,
    /// Additional custom HTTP headers to include with probe requests.
    pub custom_headers: HeaderMap,
    /// Optional HTTP / HTTPS / SOCKS5 proxy configuration. Default: None (direct).
    pub proxy: Option<ProxyConfig>,
}

impl Default for ProbeOptions {
    fn default() -> Self {
        Self {
            connect_timeout: Duration::from_secs(10),
            request_timeout: Duration::from_secs(30),
            max_redirects: 10,
            user_agent: "FetchBird/0.1.0 (Android; Rust)".to_string(),
            verify_ranges: true,
            destination_policy: NetworkDestinationPolicy::default(),
            custom_headers: HeaderMap::new(),
            proxy: None,
        }
    }
}

impl ProbeOptions {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_connect_timeout(mut self, timeout: Duration) -> Self {
        self.connect_timeout = timeout;
        self
    }

    pub fn with_request_timeout(mut self, timeout: Duration) -> Self {
        self.request_timeout = timeout;
        self
    }

    pub fn with_max_redirects(mut self, max: usize) -> Self {
        self.max_redirects = max;
        self
    }

    pub fn with_user_agent(mut self, ua: impl Into<String>) -> Self {
        self.user_agent = ua.into();
        self
    }

    pub fn with_verify_ranges(mut self, verify: bool) -> Self {
        self.verify_ranges = verify;
        self
    }

    pub fn with_destination_policy(mut self, policy: NetworkDestinationPolicy) -> Self {
        self.destination_policy = policy;
        self
    }

    pub fn with_header(
        mut self,
        name: reqwest::header::HeaderName,
        value: reqwest::header::HeaderValue,
    ) -> Self {
        self.custom_headers.insert(name, value);
        self
    }

    pub fn with_proxy(mut self, proxy: ProxyConfig) -> Self {
        self.proxy = Some(proxy);
        self
    }
}
