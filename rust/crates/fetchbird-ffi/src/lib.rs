#![allow(clippy::empty_line_after_doc_comments)]
uniffi::include_scaffolding!("fetchbird");

pub fn get_engine_version() -> String {
    "FetchBird Rust Engine v0.1.0-alpha".to_string()
}

pub fn check_storage_capacity(path: String, required_bytes: u64) -> bool {
    fetchbird_storage::StorageManager::verify_capacity(std::path::Path::new(&path), required_bytes)
        .unwrap_or(false)
}
