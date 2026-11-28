//! Robust HTTP `Content-Range` header parser and validator.
//!
//! Validates syntax per RFC 9110 Â§14.4 / RFC 7233 Â§4.2:
//! `Content-Range = range-unit SP ( range-resp / unsatisfied-range )`
//! `range-resp   = incl-range "/" ( complete-length / "*" )`
//! `incl-range   = first-pos "-" last-pos`

use crate::error::{ProbeError, Result};

/// Parsed Content-Range header information.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct ContentRange {
    /// Starting byte offset (inclusive), if a range was returned.
    pub start: Option<u64>,
    /// Ending byte offset (inclusive), if a range was returned.
    pub end: Option<u64>,
    /// Total entity size, if known. `None` if the server returned `*`.
    pub total: Option<u64>,
}

impl ContentRange {
    /// Parse a raw `Content-Range` header string.
    pub fn parse(raw: &str) -> Result<Self> {
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            return Err(ProbeError::MalformedHeader {
                name: "Content-Range".to_string(),
                reason: "Empty Content-Range header".to_string(),
            });
        }

        // Expected format: "bytes <range>/<total>"
        let (unit, rest) = trimmed
            .split_once(' ')
            .ok_or_else(|| ProbeError::MalformedHeader {
                name: "Content-Range".to_string(),
                reason: format!("Missing range-unit separator: '{trimmed}'"),
            })?;

        if !unit.eq_ignore_ascii_case("bytes") {
            return Err(ProbeError::MalformedHeader {
                name: "Content-Range".to_string(),
                reason: format!("Unsupported range-unit '{unit}', expected 'bytes'"),
            });
        }

        let (range_part, total_part) =
            rest.trim()
                .split_once('/')
                .ok_or_else(|| ProbeError::MalformedHeader {
                    name: "Content-Range".to_string(),
                    reason: format!("Missing slash delimiter: '{rest}'"),
                })?;

        let total = if total_part.trim() == "*" {
            None
        } else {
            let total_val =
                total_part
                    .trim()
                    .parse::<u64>()
                    .map_err(|_| ProbeError::MalformedHeader {
                        name: "Content-Range".to_string(),
                        reason: format!("Invalid total length integer: '{total_part}'"),
                    })?;
            Some(total_val)
        };

        if range_part.trim() == "*" {
            return Ok(Self {
                start: None,
                end: None,
                total,
            });
        }

        let (start_str, end_str) =
            range_part
                .trim()
                .split_once('-')
                .ok_or_else(|| ProbeError::MalformedHeader {
                    name: "Content-Range".to_string(),
                    reason: format!(
                        "Invalid byte-range syntax, expected start-end: '{range_part}'"
                    ),
                })?;

        let start = start_str
            .trim()
            .parse::<u64>()
            .map_err(|_| ProbeError::MalformedHeader {
                name: "Content-Range".to_string(),
                reason: format!("Invalid range start integer: '{start_str}'"),
            })?;

        let end = end_str
            .trim()
            .parse::<u64>()
            .map_err(|_| ProbeError::MalformedHeader {
                name: "Content-Range".to_string(),
                reason: format!("Invalid range end integer: '{end_str}'"),
            })?;

        if start > end {
            return Err(ProbeError::MalformedHeader {
                name: "Content-Range".to_string(),
                reason: format!("Range start ({start}) exceeds range end ({end})"),
            });
        }

        if let Some(total_len) = total {
            if total_len > 0 && end >= total_len {
                return Err(ProbeError::MalformedHeader {
                    name: "Content-Range".to_string(),
                    reason: format!(
                        "Range end ({end}) is out of bounds for total size ({total_len})"
                    ),
                });
            }
        }

        Ok(Self {
            start: Some(start),
            end: Some(end),
            total,
        })
    }

    /// Validate that this Content-Range matches an expected probe range `[expected_start, expected_end]`
    /// and matches the expected entity total length if provided.
    pub fn validate_probe_response(
        &self,
        expected_start: u64,
        expected_end: u64,
        expected_total: Option<u64>,
    ) -> Result<()> {
        match (self.start, self.end) {
            (Some(s), Some(e)) if s == expected_start && e == expected_end => {
                if let Some(total) = self.total {
                    if total <= expected_end {
                        return Err(ProbeError::MalformedHeader {
                            name: "Content-Range".to_string(),
                            reason: format!(
                                "Content-Range total ({total}) is less than or equal to range end ({expected_end})"
                            ),
                        });
                    }
                    if let Some(exp_total) = expected_total {
                        if total != exp_total {
                            return Err(ProbeError::MalformedHeader {
                                name: "Content-Range".to_string(),
                                reason: format!(
                                    "Content-Range total ({total}) does not match expected length ({exp_total})"
                                ),
                            });
                        }
                    }
                }
                Ok(())
            }
            (Some(s), Some(e)) => Err(ProbeError::MalformedHeader {
                name: "Content-Range".to_string(),
                reason: format!(
                    "Returned range [{s}-{e}] does not match requested probe range [{expected_start}-{expected_end}]"
                ),
            }),
            _ => Err(ProbeError::MalformedHeader {
                name: "Content-Range".to_string(),
                reason: "Expected concrete byte range, received '*'".to_string(),
            }),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_parse_valid_content_range() {
        let cr = ContentRange::parse("bytes 0-0/1048576").unwrap();
        assert_eq!(cr.start, Some(0));
        assert_eq!(cr.end, Some(0));
        assert_eq!(cr.total, Some(1048576));
        assert!(cr.validate_probe_response(0, 0, Some(1048576)).is_ok());
    }

    #[test]
    fn test_validate_nonzero_bytes_1_1() {
        let cr = ContentRange::parse("bytes 1-1/2048").unwrap();
        assert_eq!(cr.start, Some(1));
        assert_eq!(cr.end, Some(1));
        assert_eq!(cr.total, Some(2048));
        assert!(cr.validate_probe_response(1, 1, Some(2048)).is_ok());
    }

    #[test]
    fn test_validate_rejects_mismatched_offset() {
        let cr = ContentRange::parse("bytes 0-0/2048").unwrap();
        let err = cr.validate_probe_response(1, 1, Some(2048)).unwrap_err();
        assert!(matches!(err, ProbeError::MalformedHeader { .. }));
    }

    #[test]
    fn test_validate_rejects_mismatched_total() {
        let cr = ContentRange::parse("bytes 1-1/4096").unwrap();
        let err = cr.validate_probe_response(1, 1, Some(2048)).unwrap_err();
        assert!(matches!(err, ProbeError::MalformedHeader { .. }));
    }

    #[test]
    fn test_parse_unknown_total() {
        let cr = ContentRange::parse("bytes 0-0/*").unwrap();
        assert_eq!(cr.start, Some(0));
        assert_eq!(cr.end, Some(0));
        assert_eq!(cr.total, None);
        assert!(cr.validate_probe_response(0, 0, None).is_ok());
    }

    #[test]
    fn test_parse_unsatisfied_range() {
        let cr = ContentRange::parse("bytes */0").unwrap();
        assert_eq!(cr.start, None);
        assert_eq!(cr.end, None);
        assert_eq!(cr.total, Some(0));
    }

    #[test]
    fn test_reject_inverted_range() {
        let err = ContentRange::parse("bytes 50-10/100").unwrap_err();
        assert!(matches!(err, ProbeError::MalformedHeader { .. }));
    }

    #[test]
    fn test_reject_out_of_bounds() {
        let err = ContentRange::parse("bytes 0-100/100").unwrap_err();
        assert!(matches!(err, ProbeError::MalformedHeader { .. }));
    }
}
