//! Robust suggested filename extraction and sanitization from HTTP headers and URLs.

use reqwest::Url;

/// Extract and sanitize a suggested filename from Content-Disposition header and/or final URL.
pub fn extract_suggested_filename(
    content_disposition: Option<&str>,
    final_url: &str,
) -> Option<String> {
    if let Some(cd) = content_disposition {
        if let Some(parsed) = parse_content_disposition(cd) {
            if let Some(sanitized) = sanitize_filename(&parsed) {
                return Some(sanitized);
            }
        }
    }

    // Fallback to URL path segment
    if let Ok(parsed_url) = Url::parse(final_url) {
        if let Some(path_segments) = parsed_url.path_segments() {
            let segments: Vec<&str> = path_segments.filter(|s| !s.is_empty()).collect();
            if let Some(&last) = segments.last() {
                let decoded = percent_decode_str(last);
                if let Some(sanitized) = sanitize_filename(&decoded) {
                    return Some(sanitized);
                }
            }
        }
    }

    None
}

/// Parse Content-Disposition header per RFC 6266 and RFC 5987.
/// Prioritizes `filename*=` (UTF-8 encoded) over legacy `filename=`.
pub fn parse_content_disposition(header: &str) -> Option<String> {
    let mut filename_star = None;
    let mut filename_regular = None;

    // Split on semicolons outside of quotes
    for part in split_header_params(header) {
        let trimmed = part.trim();
        if let Some(idx) = trimmed.find('=') {
            let key = trimmed[..idx].trim().to_ascii_lowercase();
            let val = trimmed[idx + 1..].trim();

            if key == "filename*" {
                filename_star = parse_rfc5987_filename(val);
            } else if key == "filename" && filename_regular.is_none() {
                filename_regular = parse_regular_filename(val);
            }
        }
    }

    filename_star.or(filename_regular)
}

/// Parse RFC 5987 encoded value, e.g., `UTF-8''filename%20with%20spaces.ext`
fn parse_rfc5987_filename(val: &str) -> Option<String> {
    let unquoted = strip_quotes(val);
    let parts: Vec<&str> = unquoted.splitn(3, '\'').collect();
    if parts.len() == 3 {
        let encoding = parts[0].to_ascii_lowercase();
        if encoding == "utf-8" || encoding == "utf8" {
            let encoded_text = parts[2];
            return Some(percent_decode_str(encoded_text));
        }
    }
    None
}

/// Parse regular filename parameter, e.g. `"my_file.pdf"` or `my_file.pdf`
fn parse_regular_filename(val: &str) -> Option<String> {
    let unquoted = strip_quotes(val);
    if unquoted.is_empty() {
        None
    } else {
        Some(unquoted.to_string())
    }
}

fn strip_quotes(val: &str) -> &str {
    let trimmed = val.trim();
    if (trimmed.starts_with('"') && trimmed.ends_with('"'))
        || (trimmed.starts_with('\'') && trimmed.ends_with('\''))
    {
        if trimmed.len() >= 2 {
            &trimmed[1..trimmed.len() - 1]
        } else {
            trimmed
        }
    } else {
        trimmed
    }
}

fn split_header_params(header: &str) -> Vec<String> {
    let mut params = Vec::new();
    let mut current = String::new();
    let mut in_quotes = false;

    for ch in header.chars() {
        match ch {
            '"' => {
                in_quotes = !in_quotes;
                current.push(ch);
            }
            ';' if !in_quotes => {
                if !current.trim().is_empty() {
                    params.push(std::mem::take(&mut current));
                }
            }
            _ => current.push(ch),
        }
    }

    if !current.trim().is_empty() {
        params.push(current);
    }

    params
}

/// Percent-decodes a UTF-8 percent-encoded string.
fn percent_decode_str(input: &str) -> String {
    let mut bytes = Vec::with_capacity(input.len());
    let mut chars = input.bytes();

    while let Some(b) = chars.next() {
        if b == b'%' {
            let h1 = chars.next();
            let h2 = chars.next();
            if let (Some(h1), Some(h2)) = (h1, h2) {
                if let Ok(byte_val) =
                    u8::from_str_radix(&format!("{}{}", h1 as char, h2 as char), 16)
                {
                    bytes.push(byte_val);
                    continue;
                }
                bytes.push(b'%');
                bytes.push(h1);
                bytes.push(h2);
            } else {
                bytes.push(b'%');
                if let Some(h1) = h1 {
                    bytes.push(h1);
                }
            }
        } else {
            bytes.push(b);
        }
    }

    String::from_utf8_lossy(&bytes).to_string()
}

/// Sanitize filename: strip paths, control characters, Windows reserved names and truncate safely.
pub fn sanitize_filename(input: &str) -> Option<String> {
    let mut clean = String::with_capacity(input.len());

    for ch in input.chars() {
        // Disallow path traversal and control characters
        match ch {
            '/' | '\\' | ':' | '*' | '?' | '"' | '<' | '>' | '|' | '\0'..='\x1f' | '\x7f' => {
                clean.push('_');
            }
            _ => clean.push(ch),
        }
    }

    // Replace directory traversal sequences like ".."
    while clean.contains("..") {
        clean = clean.replace("..", "__");
    }

    let trimmed = clean.trim().trim_matches('.').trim_matches('_').trim();
    if trimmed.is_empty() {
        return None;
    }

    // Check Windows reserved device names
    let upper = trimmed.to_ascii_uppercase();
    let reserved = [
        "CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8",
        "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    ];

    let base_name = upper.split('.').next().unwrap_or(&upper);
    if reserved.contains(&base_name) {
        return Some(format!("_{trimmed}"));
    }

    // Limit maximum length to 255 bytes safely on UTF-8 char boundary
    if trimmed.len() > 255 {
        let mut end = 255;
        while end > 0 && !trimmed.is_char_boundary(end) {
            end -= 1;
        }
        Some(trimmed[..end].to_string())
    } else {
        Some(trimmed.to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_content_disposition_regular() {
        let header = "attachment; filename=\"report_2026.pdf\"";
        let parsed = parse_content_disposition(header);
        assert_eq!(parsed.as_deref(), Some("report_2026.pdf"));
    }

    #[test]
    fn test_content_disposition_rfc5987() {
        let header = "attachment; filename*=UTF-8''invoice%20final.pdf";
        let parsed = parse_content_disposition(header);
        assert_eq!(parsed.as_deref(), Some("invoice final.pdf"));
    }

    #[test]
    fn test_content_disposition_star_priority() {
        let header = "attachment; filename=\"fallback.pdf\"; filename*=UTF-8''preferred.pdf";
        let parsed = parse_content_disposition(header);
        assert_eq!(parsed.as_deref(), Some("preferred.pdf"));
    }

    #[test]
    fn test_filename_sanitization_traversal() {
        let bad = "../../etc/passwd";
        let clean = sanitize_filename(bad);
        assert_eq!(clean.as_deref(), Some("etc_passwd"));
    }

    #[test]
    fn test_windows_reserved_device_name() {
        let bad = "CON.txt";
        let clean = sanitize_filename(bad);
        assert_eq!(clean.as_deref(), Some("_CON.txt"));
    }

    #[test]
    fn test_url_fallback() {
        let filename =
            extract_suggested_filename(None, "https://example.com/files/archive%20v1.zip?auth=123");
        assert_eq!(filename.as_deref(), Some("archive v1.zip"));
    }
}
