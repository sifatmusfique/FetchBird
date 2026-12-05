//! Asynchronous HTTP/HTTPS metadata probe engine.

use reqwest::header::{
    HeaderMap, HeaderValue, ACCEPT_ENCODING, ACCEPT_RANGES, CONTENT_DISPOSITION, CONTENT_LENGTH,
    CONTENT_RANGE, CONTENT_TYPE, ETAG, LAST_MODIFIED, RANGE,
};
use reqwest::redirect::Policy;
use reqwest::{Client, Method, Response, StatusCode, Url};
use std::net::IpAddr;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use tracing::{debug, warn};

use crate::content_range::ContentRange;
use crate::error::{ProbeError, Result};
use crate::filename::extract_suggested_filename;
use crate::redact::redact_url;
use crate::resolver::PolicyAwareResolver;
use crate::types::{EtagInfo, HttpMetadata, NetworkDestinationPolicy, ProbeOptions, RangeSupport};

/// Production-grade HTTP metadata prober powered by Tokio, Reqwest, and Rustls.
pub struct HttpProbe {
    client: Client,
    options: ProbeOptions,
    redirect_counter: Arc<AtomicUsize>,
}

impl HttpProbe {
    /// Create a new HttpProbe with given options.
    pub fn new(options: ProbeOptions) -> Result<Self> {
        let redirect_counter = Arc::new(AtomicUsize::new(0));
        let counter_clone = Arc::clone(&redirect_counter);
        let max_redirects = options.max_redirects;
        let dest_policy = options.destination_policy;

        let redirect_policy = Policy::custom(move |attempt| {
            if attempt.previous().len() >= max_redirects {
                attempt.error(ProbeError::TooManyRedirects {
                    limit: max_redirects,
                })
            } else if let Err(err) = check_destination_policy(attempt.url(), dest_policy) {
                attempt.error(err)
            } else {
                counter_clone.fetch_add(1, Ordering::Relaxed);
                attempt.follow()
            }
        });

        let mut headers = options.custom_headers.clone();
        // Enforce identity encoding to avoid transparent compression skewing byte offsets
        headers.insert(ACCEPT_ENCODING, HeaderValue::from_static("identity"));

        let mut client_builder = Client::builder()
            .use_rustls_tls()
            .no_gzip()
            .no_brotli()
            .no_deflate()
            .no_zstd()
            .dns_resolver(Arc::new(PolicyAwareResolver::new(
                options.destination_policy,
            )))
            .connect_timeout(options.connect_timeout)
            .timeout(options.request_timeout)
            .redirect(redirect_policy)
            .user_agent(&options.user_agent)
            .default_headers(headers);

        if let Some(ref proxy_cfg) = options.proxy {
            let proxy = proxy_cfg
                .to_reqwest_proxy()
                .map_err(ProbeError::Network)?;
            client_builder = client_builder.proxy(proxy);
        }

        let client = client_builder
            .build()
            .map_err(|e| ProbeError::Network(format!("Failed to build HTTP client: {e}")))?;

        Ok(Self {
            client,
            options,
            redirect_counter,
        })
    }

    /// Perform asynchronous metadata probing for the specified target URL.
    pub async fn probe(&self, url: &str) -> Result<HttpMetadata> {
        debug!("Beginning HTTP probe for: {}", redact_url(url));
        self.redirect_counter.store(0, Ordering::Relaxed);

        let parsed_url = Url::parse(url).map_err(|e| {
            ProbeError::InvalidUrl(redact_url(&format!("Invalid probe URL '{url}': {e}")))
        })?;

        // Enforce destination policy before any network connection
        check_destination_policy(&parsed_url, self.options.destination_policy)?;

        // Phase 1: Attempt HEAD probe first
        let head_result = self.execute_head(url).await;

        match head_result {
            Ok(head_resp) => {
                let status = head_resp.status();
                let final_url = head_resp.url().to_string();

                if status.is_success() {
                    self.handle_head_success(head_resp, &final_url).await
                } else if status == StatusCode::METHOD_NOT_ALLOWED
                    || status == StatusCode::NOT_IMPLEMENTED
                    || status == StatusCode::BAD_REQUEST
                {
                    debug!(
                        "HEAD request rejected with status {}, falling back to bounded GET",
                        status
                    );
                    self.execute_get_range_probe(url, None).await
                } else if status.is_redirection() {
                    Err(ProbeError::TooManyRedirects {
                        limit: self.options.max_redirects,
                    })
                } else {
                    Err(ProbeError::HttpStatus {
                        status: status.as_u16(),
                        message: status.canonical_reason().unwrap_or("Error").to_string(),
                    })
                }
            }
            Err(e) => {
                // If HEAD failed with network error, attempt bounded GET as fallback
                debug!(
                    "HEAD probe returned error ({:?}), attempting bounded GET fallback",
                    e
                );
                self.execute_get_range_probe(url, None).await
            }
        }
    }

    /// Execute HEAD request on target URL.
    async fn execute_head(&self, url: &str) -> std::result::Result<Response, reqwest::Error> {
        self.client
            .request(Method::HEAD, url)
            .header(ACCEPT_ENCODING, HeaderValue::from_static("identity"))
            .send()
            .await
    }

    /// Process a successful (HTTP 200 OK) HEAD response.
    async fn handle_head_success(
        &self,
        head_resp: Response,
        final_url: &str,
    ) -> Result<HttpMetadata> {
        let headers = head_resp.headers().clone();
        let status_code = head_resp.status().as_u16();
        let redirect_count = self.redirect_counter.load(Ordering::Relaxed);

        let content_length = parse_content_length(&headers);
        let content_type = parse_content_type(&headers);
        let suggested_filename = extract_suggested_filename(
            headers
                .get(CONTENT_DISPOSITION)
                .and_then(|v| v.to_str().ok()),
            final_url,
        );
        let etag = headers
            .get(ETAG)
            .and_then(|v| v.to_str().ok())
            .and_then(EtagInfo::parse);
        let last_modified = headers
            .get(LAST_MODIFIED)
            .and_then(|v| v.to_str().ok())
            .map(String::from);

        let advertised_ranges = headers
            .get(ACCEPT_RANGES)
            .and_then(|v| v.to_str().ok())
            .map(|v| v.trim().eq_ignore_ascii_case("bytes"))
            .unwrap_or(false);

        // If active verification is requested, perform bounded GET range probe
        if self.options.verify_ranges {
            let range_probe_result = self
                .execute_get_range_probe(final_url, content_length)
                .await;
            match range_probe_result {
                Ok(mut verified_meta) => {
                    // Retain any richer metadata extracted during HEAD if missing in GET
                    if verified_meta.content_type.is_none() {
                        verified_meta.content_type = content_type;
                    }
                    if verified_meta.suggested_filename.is_none() {
                        verified_meta.suggested_filename = suggested_filename;
                    }
                    if verified_meta.etag.is_none() {
                        verified_meta.etag = etag;
                    }
                    if verified_meta.last_modified.is_none() {
                        verified_meta.last_modified = last_modified;
                    }
                    if verified_meta.content_length.is_none() {
                        verified_meta.content_length = content_length;
                    }
                    return Ok(verified_meta);
                }
                Err(e @ ProbeError::MalformedHeader { .. }) => {
                    return Err(e);
                }
                Err(e) => {
                    warn!(
                        "Active range verification probe failed: {:?}; falling back to HEAD metadata",
                        e
                    );
                }
            }
        }

        let range_support = if advertised_ranges {
            RangeSupport::AdvertisedOnly
        } else {
            RangeSupport::Unknown
        };

        Ok(HttpMetadata {
            final_url: final_url.to_string(),
            content_length,
            content_type,
            suggested_filename,
            etag,
            last_modified,
            range_support,
            status_code,
            redirect_count,
        })
    }

    /// Execute a bounded GET probe.
    ///
    /// For resources of at least 2 bytes (or `head_content_length >= Some(2)`),
    /// sends `Range: bytes=1-1` to verify true nonzero offset seeking.
    /// For 1-byte or unknown files, probes `bytes=0-0` (and verifies `1-1` if total >= 2).
    async fn execute_get_range_probe(
        &self,
        url: &str,
        head_content_length: Option<u64>,
    ) -> Result<HttpMetadata> {
        let (req_start, req_end) = match head_content_length {
            Some(len) if len >= 2 => (1, 1),
            _ => (0, 0),
        };

        let range_header_val = format!("bytes={req_start}-{req_end}");

        let resp = self
            .client
            .request(Method::GET, url)
            .header(
                RANGE,
                HeaderValue::from_str(&range_header_val).map_err(|e| {
                    ProbeError::MalformedHeader {
                        name: "Range".to_string(),
                        reason: e.to_string(),
                    }
                })?,
            )
            .header(ACCEPT_ENCODING, HeaderValue::from_static("identity"))
            .send()
            .await
            .map_err(ProbeError::from)?;

        let status = resp.status();
        let final_url = resp.url().to_string();
        let headers = resp.headers().clone();
        let redirect_count = self.redirect_counter.load(Ordering::Relaxed);

        // Crucial invariant: Immediately drop the response stream to prevent downloading body
        drop(resp);

        let content_type = parse_content_type(&headers);
        let suggested_filename = extract_suggested_filename(
            headers
                .get(CONTENT_DISPOSITION)
                .and_then(|v| v.to_str().ok()),
            &final_url,
        );
        let etag = headers
            .get(ETAG)
            .and_then(|v| v.to_str().ok())
            .and_then(EtagInfo::parse);
        let last_modified = headers
            .get(LAST_MODIFIED)
            .and_then(|v| v.to_str().ok())
            .map(String::from);

        if status == StatusCode::PARTIAL_CONTENT {
            // Server returned HTTP 206 Partial Content
            let range_header = headers
                .get(CONTENT_RANGE)
                .and_then(|v| v.to_str().ok())
                .ok_or_else(|| ProbeError::MalformedHeader {
                    name: "Content-Range".to_string(),
                    reason: "Missing Content-Range header on 206 Partial Content response"
                        .to_string(),
                })?;

            let parsed_range = ContentRange::parse(range_header)?;
            parsed_range.validate_probe_response(req_start, req_end, head_content_length)?;

            let mut total_length = parsed_range.total.or(head_content_length);

            // If initial probe was bytes=0-0 and we discovered the entity is >= 2 bytes,
            // perform secondary verification with bytes=1-1 to guarantee nonzero seek support.
            if req_start == 0 && parsed_range.total.is_some_and(|t| t >= 2) {
                let nonzero_probe = self
                    .client
                    .request(Method::GET, &final_url)
                    .header(RANGE, HeaderValue::from_static("bytes=1-1"))
                    .header(ACCEPT_ENCODING, HeaderValue::from_static("identity"))
                    .send()
                    .await
                    .map_err(ProbeError::from)?;

                let nz_status = nonzero_probe.status();
                let nz_headers = nonzero_probe.headers().clone();
                drop(nonzero_probe);

                if nz_status == StatusCode::PARTIAL_CONTENT {
                    let nz_range_header = nz_headers
                        .get(CONTENT_RANGE)
                        .and_then(|v| v.to_str().ok())
                        .ok_or_else(|| ProbeError::MalformedHeader {
                            name: "Content-Range".to_string(),
                            reason: "Missing Content-Range header on nonzero 206 response"
                                .to_string(),
                        })?;
                    let nz_parsed = ContentRange::parse(nz_range_header)?;
                    nz_parsed.validate_probe_response(1, 1, parsed_range.total)?;
                    total_length = nz_parsed.total.or(total_length);
                } else {
                    // Server accepted bytes=0-0 but failed on nonzero offset
                    return Ok(HttpMetadata {
                        final_url,
                        content_length: total_length,
                        content_type,
                        suggested_filename,
                        etag,
                        last_modified,
                        range_support: RangeSupport::Unsupported,
                        status_code: nz_status.as_u16(),
                        redirect_count,
                    });
                }
            }

            Ok(HttpMetadata {
                final_url,
                content_length: total_length,
                content_type,
                suggested_filename,
                etag,
                last_modified,
                range_support: RangeSupport::Verified,
                status_code: status.as_u16(),
                redirect_count,
            })
        } else if status == StatusCode::OK {
            // Server ignored Range header and returned full content (HTTP 200 OK)
            let total_length = parse_content_length(&headers).or(head_content_length);

            Ok(HttpMetadata {
                final_url,
                content_length: total_length,
                content_type,
                suggested_filename,
                etag,
                last_modified,
                range_support: RangeSupport::Unsupported,
                status_code: status.as_u16(),
                redirect_count,
            })
        } else if status == StatusCode::RANGE_NOT_SATISFIABLE {
            // HTTP 416: Check if empty 0-byte file (Content-Range: bytes */0)
            let is_empty_file = headers
                .get(CONTENT_RANGE)
                .and_then(|v| v.to_str().ok())
                .and_then(|cr| ContentRange::parse(cr).ok())
                .and_then(|cr| cr.total)
                == Some(0);

            let (range_support, content_length) = if is_empty_file {
                (RangeSupport::Verified, Some(0))
            } else {
                (RangeSupport::Unsupported, head_content_length)
            };

            Ok(HttpMetadata {
                final_url,
                content_length,
                content_type,
                suggested_filename,
                etag,
                last_modified,
                range_support,
                status_code: status.as_u16(),
                redirect_count,
            })
        } else {
            Err(ProbeError::HttpStatus {
                status: status.as_u16(),
                message: status.canonical_reason().unwrap_or("Error").to_string(),
            })
        }
    }
}

/// Validate whether a target URL complies with the given NetworkDestinationPolicy.
pub fn check_destination_policy(url: &Url, policy: NetworkDestinationPolicy) -> Result<()> {
    match policy {
        NetworkDestinationPolicy::AllowAll => Ok(()),
        NetworkDestinationPolicy::RestrictPrivateNetworks => {
            let Some(host_str) = url.host_str() else {
                return Err(ProbeError::InvalidUrl(redact_url(url.as_str())));
            };

            let host_lower = host_str.to_ascii_lowercase();
            if host_lower == "localhost"
                || host_lower.ends_with(".localhost")
                || host_lower.ends_with(".local")
            {
                return Err(ProbeError::RestrictedDestination {
                    url: redact_url(url.as_str()),
                    reason:
                        "Localhost and .local domains are blocked by RestrictPrivateNetworks policy"
                            .to_string(),
                });
            }

            if let Ok(ip) = host_str.parse::<IpAddr>() {
                if is_restricted_ip(&ip) {
                    return Err(ProbeError::RestrictedDestination {
                        url: redact_url(url.as_str()),
                        reason: format!(
                            "IP address '{ip}' is blocked by RestrictPrivateNetworks policy"
                        ),
                    });
                }
            }

            Ok(())
        }
    }
}

/// Check if an IP address belongs to private, loopback, link-local, or non-routable ranges.
pub(crate) fn is_restricted_ip(ip: &IpAddr) -> bool {
    match ip {
        IpAddr::V4(ipv4) => {
            let octets = ipv4.octets();
            ipv4.is_loopback()
                || ipv4.is_private()
                || ipv4.is_link_local()
                || ipv4.is_broadcast()
                || ipv4.is_unspecified()
                // Carrier-Grade NAT (RFC 6598: 100.64.0.0/10)
                || (octets[0] == 100 && (octets[1] & 0xC0) == 64)
                // Benchmark testing (RFC 2544: 198.18.0.0/15)
                || (octets[0] == 198 && (octets[1] & 0xFE) == 18)
                // Documentation blocks (RFC 5737: 192.0.2.0/24, 198.51.100.0/24, 203.0.113.0/24)
                || (octets[0] == 192 && octets[1] == 0 && octets[2] == 2)
                || (octets[0] == 198 && octets[1] == 51 && octets[2] == 100)
                || (octets[0] == 203 && octets[1] == 0 && octets[2] == 113)
        }
        IpAddr::V6(ipv6) => {
            let octets = ipv6.octets();
            ipv6.is_loopback()
                || ipv6.is_unspecified()
                // Unique Local Address (RFC 4193: fc00::/7)
                || ((octets[0] & 0xFE) == 0xFC)
                // Link-local unicast (RFC 4291: fe80::/10)
                || (octets[0] == 0xFE && (octets[1] & 0xC0) == 0x80)
        }
    }
}

/// Helper to parse standard Content-Length header.
fn parse_content_length(headers: &HeaderMap) -> Option<u64> {
    headers
        .get(CONTENT_LENGTH)
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.trim().parse::<u64>().ok())
}

/// Helper to parse Content-Type header.
fn parse_content_type(headers: &HeaderMap) -> Option<String> {
    headers
        .get(CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .map(|s| s.split(';').next().unwrap_or(s).trim().to_string())
}

/// High-level convenience function to probe a URL with default options.
pub async fn probe_url(url: &str) -> Result<HttpMetadata> {
    let prober = HttpProbe::new(ProbeOptions::default())?;
    prober.probe(url).await
}

/// High-level convenience function to probe a URL with custom options.
pub async fn probe_url_with_options(url: &str, options: ProbeOptions) -> Result<HttpMetadata> {
    let prober = HttpProbe::new(options)?;
    prober.probe(url).await
}
