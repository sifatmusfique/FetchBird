//! URL and credential redaction utilities for safe logging and error reporting.

use reqwest::Url;

/// Redact sensitive userinfo and credentials from a URL string.
///
/// Query parameter keys that typically contain secret tokens (e.g., `token`, `key`,
/// `secret`, `signature`, `auth`) have their values replaced with `***`.
pub fn redact_url(url_str: &str) -> String {
    let Ok(mut url) = Url::parse(url_str) else {
        return mask_raw_url(url_str);
    };

    // Redact password if present
    if url.password().is_some() {
        let _ = url.set_password(Some("***"));
    }

    // Redact username if present to prevent token leakage (e.g. API keys passed as usernames)
    if !url.username().is_empty() {
        let _ = url.set_username("***");
    }

    // Redact sensitive query parameters
    let sensitive_keys = [
        "token",
        "access_token",
        "auth",
        "authorization",
        "key",
        "api_key",
        "apikey",
        "secret",
        "sig",
        "signature",
        "credential",
        "password",
        "pass",
        "pwd",
        "session",
        "session_id",
        "bearer",
    ];

    if url.query().is_some() {
        let pairs: Vec<(String, String)> = url
            .query_pairs()
            .map(|(k, v)| {
                let lower_k = k.to_ascii_lowercase();
                if sensitive_keys.iter().any(|&s| lower_k.contains(s)) {
                    (k.into_owned(), "***".to_string())
                } else {
                    (k.into_owned(), v.into_owned())
                }
            })
            .collect();

        url.query_pairs_mut().clear().extend_pairs(pairs.iter());
    }

    url.to_string()
}

/// Redact URLs and credentials embedded inside arbitrary error strings or messages.
pub fn redact_url_or_text(text: &str) -> String {
    if Url::parse(text).is_ok() {
        return redact_url(text);
    }

    let mut result = String::with_capacity(text.len());
    let mut rest = text;

    while let Some(proto_pos) = [
        rest.find("https://"),
        rest.find("http://"),
        rest.find("socks5h://"),
        rest.find("socks5://"),
    ]
    .into_iter()
    .flatten()
    .min()
    {
        result.push_str(&rest[..proto_pos]);
        let url_start = &rest[proto_pos..];

        let end_pos = url_start
            .find(|c: char| c.is_whitespace() || c == ')' || c == '"' || c == '\'' || c == '>')
            .unwrap_or(url_start.len());

        let raw_url = &url_start[..end_pos];
        result.push_str(&redact_url(raw_url));
        rest = &url_start[end_pos..];
    }
    result.push_str(rest);
    mask_raw_url(&result)
}

/// Fallback masking for malformed URL strings or raw userinfo in text.
fn mask_raw_url(raw: &str) -> String {
    if let Some(at_idx) = raw.find('@') {
        if let Some(proto_idx) = raw.find("://") {
            let start = proto_idx + 3;
            if start < at_idx {
                return format!("{}***@{}", &raw[..start], &raw[at_idx + 1..]);
            }
        }
    }
    raw.to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_redact_url_credentials() {
        let url = "https://user:secret123@example.com/file.zip";
        let redacted = redact_url(url);
        assert!(!redacted.contains("secret123"));
        assert!(!redacted.contains("user:"));
        assert!(redacted.contains("***"));
    }

    #[test]
    fn test_redact_query_tokens() {
        let url = "https://example.com/file.zip?api_key=SECRET999&name=archive.zip";
        let redacted = redact_url(url);
        assert!(!redacted.contains("SECRET999"));
        assert!(redacted.contains("api_key=***"));
        assert!(redacted.contains("name=archive.zip"));
    }

    #[test]
    fn test_redact_embedded_error_message() {
        let msg = "error sending request for url (https://admin:pwd_secret@example.com/download.tar.gz?auth=TOKEN_SECRET): connection reset";
        let redacted = redact_url_or_text(msg);
        assert!(!redacted.contains("pwd_secret"));
        assert!(!redacted.contains("TOKEN_SECRET"));
        assert!(redacted.contains("auth=***"));
        assert!(redacted.contains("download.tar.gz"));
    }

    #[test]
    fn test_clean_url_unchanged() {
        let url = "https://example.com/downloads/file.iso";
        assert_eq!(redact_url(url), url);
    }
}
