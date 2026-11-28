//! HTTP representation and conditional byte-range resume validation.
//!
//! Implements FB-007: RFC 9110 Section 13.1.2 validator comparison rules, strong vs weak ETags,
//! If-Range conditional header generation, Last-Modified fallbacks, and 206 vs 200 response
//! classification.

use reqwest::header::{HeaderMap, HeaderValue, CONTENT_RANGE, IF_RANGE, RANGE};
use reqwest::StatusCode;

use crate::content_range::ContentRange;
use crate::download::DownloadError;
use crate::types::HttpMetadata;

/// Decision produced by evaluating whether a previous download session can be resumed.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ResumeDecision {
    /// Safe to resume from safe_offset using strong ETag.
    SafeWithEtag {
        etag: String,
        safe_offset: u64,
        total_size: u64,
    },
    /// Safe to resume from safe_offset using Last-Modified HTTP-date validator.
    SafeWithLastModified {
        last_modified: String,
        safe_offset: u64,
        total_size: u64,
    },
    /// The remote entity changed (ETag, Last-Modified, or length mismatch).
    /// Partial staging must be discarded and transfer restarted from byte 0.
    EntityChanged { reason: String },
    /// Server does not support or dropped byte-range requests.
    RangeUnsupported,
    /// Unsafe to resume because representation stability cannot be verified (e.g. weak ETag or no validator).
    UnsafeCannotValidate { reason: String },
}

impl ResumeDecision {
    /// Returns true if it is safe to resume from the given offset.
    pub fn is_safe(&self) -> bool {
        matches!(
            self,
            ResumeDecision::SafeWithEtag { .. } | ResumeDecision::SafeWithLastModified { .. }
        )
    }

    /// Return the safe byte offset to resume from, or 0 if restarting.
    pub fn safe_offset(&self) -> u64 {
        match self {
            ResumeDecision::SafeWithEtag { safe_offset, .. } => *safe_offset,
            ResumeDecision::SafeWithLastModified { safe_offset, .. } => *safe_offset,
            _ => 0,
        }
    }
}

/// Action to take based on the server's HTTP response to a conditional resume request.
#[derive(Debug, PartialEq, Eq)]
pub enum ResumeResponseAction {
    /// Server returned 206 Partial Content: validator accepted; append from offset.
    AppendFromOffset {
        start: u64,
        end: u64,
        total: Option<u64>,
    },
    /// Server returned 200 OK: validator mismatched or range ignored.
    /// Server sent entire representation from byte 0 per RFC 9110 Section 13.1.2.
    RestartFullStream,
    /// Server returned 412 Precondition Failed: entity modified.
    PreconditionFailed,
    /// Server returned 416 Range Not Satisfiable: offset beyond entity.
    RangeNotSatisfiable,
    /// Unexpected status code.
    UnexpectedStatus(u16),
}

/// Validator responsible for evaluating and executing conditional byte-range resumptions.
pub struct ResumeValidator;

impl ResumeValidator {
    /// Evaluate whether an interrupted download can be safely resumed.
    pub fn evaluate(
        previous: &HttpMetadata,
        current: &HttpMetadata,
        safe_offset: u64,
    ) -> ResumeDecision {
        // 1. Verify byte-range support
        if !current.supports_ranges() {
            return ResumeDecision::RangeUnsupported;
        }

        // 2. Check total entity size
        match (previous.content_length, current.content_length) {
            (Some(prev_len), Some(curr_len)) if prev_len != curr_len => {
                return ResumeDecision::EntityChanged {
                    reason: format!("Content-Length changed from {prev_len} to {curr_len}"),
                };
            }
            (Some(prev_len), _) if safe_offset > prev_len => {
                return ResumeDecision::EntityChanged {
                    reason: format!("Safe offset {safe_offset} exceeds entity length {prev_len}"),
                };
            }
            (None, _) | (_, None) => {
                return ResumeDecision::UnsafeCannotValidate {
                    reason: "Entity length is unknown; range resume requires known length"
                        .to_string(),
                };
            }
            _ => {}
        }
        let total_size = current.content_length.unwrap();

        if safe_offset == 0 {
            if let Some(ref etag) = current.etag {
                if !etag.is_weak {
                    return ResumeDecision::SafeWithEtag {
                        etag: etag
                            .to_if_range_header()
                            .unwrap_or_else(|| format!("\"{}\"", etag.value)),
                        safe_offset: 0,
                        total_size,
                    };
                }
            }
            if let Some(ref lm) = current.last_modified {
                return ResumeDecision::SafeWithLastModified {
                    last_modified: lm.clone(),
                    safe_offset: 0,
                    total_size,
                };
            }
        }

        // 3. Evaluate ETag validators per RFC 9110 Section 13.1.2
        match (&previous.etag, &current.etag) {
            (Some(prev_etag), Some(curr_etag)) => {
                if prev_etag.is_weak || curr_etag.is_weak {
                    return ResumeDecision::UnsafeCannotValidate {
                        reason: "Weak ETags (W/\"...\"\") represent semantic equivalence and cannot guarantee byte-for-byte octet identity for range requests per RFC 9110 Section 13.1.2".to_string(),
                    };
                }
                if prev_etag.value != curr_etag.value {
                    return ResumeDecision::EntityChanged {
                        reason: format!(
                            "Strong ETag changed from '{}' to '{}'",
                            prev_etag.raw, curr_etag.raw
                        ),
                    };
                }
                return ResumeDecision::SafeWithEtag {
                    etag: prev_etag
                        .to_if_range_header()
                        .unwrap_or_else(|| format!("\"{}\"", prev_etag.value)),
                    safe_offset,
                    total_size,
                };
            }
            (Some(prev_etag), None) => {
                return ResumeDecision::EntityChanged {
                    reason: format!("Server previously provided ETag '{}' but current representation has no ETag", prev_etag.raw),
                };
            }
            (None, Some(curr_etag)) => {
                return ResumeDecision::EntityChanged {
                    reason: format!(
                        "Server previously had no ETag but current representation has ETag '{}'",
                        curr_etag.raw
                    ),
                };
            }
            (None, None) => {}
        }

        // 4. Fallback to Last-Modified if no ETag
        match (&previous.last_modified, &current.last_modified) {
            (Some(prev_lm), Some(curr_lm)) => {
                if prev_lm != curr_lm {
                    return ResumeDecision::EntityChanged {
                        reason: format!("Last-Modified changed from '{prev_lm}' to '{curr_lm}'"),
                    };
                }
                ResumeDecision::SafeWithLastModified {
                    last_modified: curr_lm.clone(),
                    safe_offset,
                    total_size,
                }
            }
            _ => ResumeDecision::UnsafeCannotValidate {
                reason: "No strong ETag or Last-Modified timestamp available to validate representation stability".to_string(),
            },
        }
    }

    /// Construct conditional HTTP headers (`If-Range` and `Range`) for a resume request.
    pub fn build_conditional_headers(decision: &ResumeDecision) -> Option<HeaderMap> {
        match decision {
            ResumeDecision::SafeWithEtag {
                etag,
                safe_offset,
                total_size,
            } => {
                let mut headers = HeaderMap::new();
                if let Ok(val) = HeaderValue::from_str(etag) {
                    headers.insert(IF_RANGE, val);
                }
                let range_val = format!("bytes={}-{}", safe_offset, total_size.saturating_sub(1));
                if let Ok(val) = HeaderValue::from_str(&range_val) {
                    headers.insert(RANGE, val);
                }
                Some(headers)
            }
            ResumeDecision::SafeWithLastModified {
                last_modified,
                safe_offset,
                total_size,
            } => {
                let mut headers = HeaderMap::new();
                if let Ok(val) = HeaderValue::from_str(last_modified) {
                    headers.insert(IF_RANGE, val);
                }
                let range_val = format!("bytes={}-{}", safe_offset, total_size.saturating_sub(1));
                if let Ok(val) = HeaderValue::from_str(&range_val) {
                    headers.insert(RANGE, val);
                }
                Some(headers)
            }
            _ => None,
        }
    }

    /// Classify server HTTP response to a conditional resume request.
    pub fn classify_response(
        status: StatusCode,
        headers: &HeaderMap,
        expected_safe_offset: u64,
    ) -> Result<ResumeResponseAction, DownloadError> {
        match status {
            StatusCode::PARTIAL_CONTENT => {
                let cr_hdr = headers
                    .get(CONTENT_RANGE)
                    .ok_or(DownloadError::MissingContentRange)?;
                let cr_str = cr_hdr.to_str().map_err(|e| {
                    DownloadError::Network(format!("Malformed Content-Range header: {e}"))
                })?;
                let parsed = ContentRange::parse(cr_str).map_err(|e| {
                    DownloadError::Network(format!("Invalid Content-Range header: {e}"))
                })?;
                let start = parsed.start.ok_or_else(|| {
                    DownloadError::Network("Missing start in Content-Range".into())
                })?;
                let end = parsed
                    .end
                    .ok_or_else(|| DownloadError::Network("Missing end in Content-Range".into()))?;
                if start != expected_safe_offset {
                    return Err(DownloadError::ContentRangeMismatch {
                        expected_start: expected_safe_offset,
                        actual_start: start,
                        expected_end: end,
                        actual_end: end,
                        expected_total: parsed.total,
                        actual_total: parsed.total,
                    });
                }
                Ok(ResumeResponseAction::AppendFromOffset {
                    start,
                    end,
                    total: parsed.total,
                })
            }
            StatusCode::OK => Ok(ResumeResponseAction::RestartFullStream),
            StatusCode::PRECONDITION_FAILED => Ok(ResumeResponseAction::PreconditionFailed),
            StatusCode::RANGE_NOT_SATISFIABLE => Ok(ResumeResponseAction::RangeNotSatisfiable),
            other => Ok(ResumeResponseAction::UnexpectedStatus(other.as_u16())),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::types::{EtagInfo, RangeSupport};

    fn make_meta(etag: Option<&str>, is_weak: bool, lm: Option<&str>, len: u64) -> HttpMetadata {
        HttpMetadata {
            final_url: "https://example.com/file.bin".to_string(),
            content_length: Some(len),
            content_type: Some("application/octet-stream".to_string()),
            suggested_filename: None,
            etag: etag.map(|v| EtagInfo {
                raw: if is_weak {
                    format!("W/\"{v}\"")
                } else {
                    format!("\"{v}\"")
                },
                value: v.to_string(),
                is_weak,
            }),
            last_modified: lm.map(|s| s.to_string()),
            range_support: RangeSupport::Verified,
            status_code: 200,
            redirect_count: 0,
        }
    }

    #[test]
    fn test_evaluate_strong_etag_match() {
        let prev = make_meta(Some("abc12345"), false, None, 1000);
        let curr = make_meta(Some("abc12345"), false, None, 1000);

        let decision = ResumeValidator::evaluate(&prev, &curr, 500);
        assert!(decision.is_safe());
        assert_eq!(
            decision,
            ResumeDecision::SafeWithEtag {
                etag: "\"abc12345\"".to_string(),
                safe_offset: 500,
                total_size: 1000,
            }
        );

        let headers = ResumeValidator::build_conditional_headers(&decision).unwrap();
        assert_eq!(
            headers.get("if-range").unwrap().to_str().unwrap(),
            "\"abc12345\""
        );
        assert_eq!(
            headers.get("range").unwrap().to_str().unwrap(),
            "bytes=500-999"
        );
    }

    #[test]
    fn test_evaluate_etag_mismatch_detected() {
        let prev = make_meta(Some("v1"), false, None, 1000);
        let curr = make_meta(Some("v2"), false, None, 1000);

        let decision = ResumeValidator::evaluate(&prev, &curr, 500);
        assert!(!decision.is_safe());
        match decision {
            ResumeDecision::EntityChanged { reason } => {
                assert!(reason.contains("Strong ETag changed"));
            }
            other => panic!("Expected EntityChanged, got: {other:?}"),
        }
    }

    #[test]
    fn test_evaluate_weak_etag_rejected_for_range_resume() {
        let prev = make_meta(Some("weak1"), true, None, 1000);
        let curr = make_meta(Some("weak1"), true, None, 1000);

        let decision = ResumeValidator::evaluate(&prev, &curr, 500);
        assert!(!decision.is_safe());
        match decision {
            ResumeDecision::UnsafeCannotValidate { reason } => {
                assert!(reason.contains("Weak ETags"));
            }
            other => panic!("Expected UnsafeCannotValidate, got: {other:?}"),
        }
    }

    #[test]
    fn test_evaluate_last_modified_fallback() {
        let lm = "Wed, 21 Oct 2026 07:28:00 GMT";
        let prev = make_meta(None, false, Some(lm), 2000);
        let curr = make_meta(None, false, Some(lm), 2000);

        let decision = ResumeValidator::evaluate(&prev, &curr, 800);
        assert!(decision.is_safe());
        assert_eq!(
            decision,
            ResumeDecision::SafeWithLastModified {
                last_modified: lm.to_string(),
                safe_offset: 800,
                total_size: 2000,
            }
        );

        let headers = ResumeValidator::build_conditional_headers(&decision).unwrap();
        assert_eq!(headers.get("if-range").unwrap().to_str().unwrap(), lm);
        assert_eq!(
            headers.get("range").unwrap().to_str().unwrap(),
            "bytes=800-1999"
        );
    }

    #[test]
    fn test_classify_response_206_and_200() {
        let mut h206 = HeaderMap::new();
        h206.insert(
            CONTENT_RANGE,
            HeaderValue::from_static("bytes 500-999/1000"),
        );
        let action206 =
            ResumeValidator::classify_response(StatusCode::PARTIAL_CONTENT, &h206, 500).unwrap();
        assert_eq!(
            action206,
            ResumeResponseAction::AppendFromOffset {
                start: 500,
                end: 999,
                total: Some(1000)
            }
        );

        let h200 = HeaderMap::new();
        let action200 = ResumeValidator::classify_response(StatusCode::OK, &h200, 500).unwrap();
        assert_eq!(action200, ResumeResponseAction::RestartFullStream);

        let h412 = HeaderMap::new();
        let action412 =
            ResumeValidator::classify_response(StatusCode::PRECONDITION_FAILED, &h412, 500)
                .unwrap();
        assert_eq!(action412, ResumeResponseAction::PreconditionFailed);
    }
}
