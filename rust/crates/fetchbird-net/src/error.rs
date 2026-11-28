//! Typed error definitions for HTTP metadata probing.

use crate::redact::redact_url_or_text;
use thiserror::Error;

/// Typed errors produced during HTTP metadata probing.
#[derive(Error, Debug)]
pub enum ProbeError {
    #[error("Invalid URL: {0}")]
    InvalidUrl(String),

    #[error("Network I/O error: {0}")]
    Network(String),

    #[error("Request timed out")]
    Timeout,

    #[error("Too many redirects (exceeded limit of {limit})")]
    TooManyRedirects { limit: usize },

    #[error("Redirect loop detected for URL: {url}")]
    RedirectLoop { url: String },

    #[error("Destination rejected by network policy: {url} ({reason})")]
    RestrictedDestination { url: String, reason: String },

    #[error("HTTP error status {status}: {message}")]
    HttpStatus { status: u16, message: String },

    #[error("Malformed HTTP header '{name}': {reason}")]
    MalformedHeader { name: String, reason: String },

    #[error("Unexpected probe response: {0}")]
    UnexpectedResponse(String),
}

impl From<reqwest::Error> for ProbeError {
    fn from(err: reqwest::Error) -> Self {
        if err.is_timeout() {
            return Self::Timeout;
        }
        if err.is_redirect() {
            return Self::TooManyRedirects { limit: 10 };
        }
        if err.is_builder() {
            let msg = err.to_string();
            return Self::InvalidUrl(redact_url_or_text(&msg));
        }
        if let Some(status) = err.status() {
            return Self::HttpStatus {
                status: status.as_u16(),
                message: status.canonical_reason().unwrap_or("Unknown").to_string(),
            };
        }

        Self::Network(redact_url_or_text(&err.to_string()))
    }
}

pub type Result<T> = std::result::Result<T, ProbeError>;
