package org.fetchbird.android.ui.navigation

object FetchbirdRoutes {
    const val DOWNLOADS_HOME = "downloads_home"
    const val QUEUE_MANAGEMENT = "queue_management"
    const val ACTIVITY_HISTORY = "activity_history"
    const val SETTINGS = "settings"

    const val ADD_DOWNLOAD = "add_download"
    const val BATCH_IMPORT = "batch_import"
    const val DOWNLOAD_DETAIL = "download_detail/{downloadId}"
    const val BROWSER_SNIFFER = "browser_sniffer"
    const val AUTH_VAULT = "auth_vault/{host}/{downloadId}"
    const val BEARER_HEADERS = "bearer_headers/{host}/{downloadId}"
    const val STORAGE_CONFLICT = "storage_conflict/{downloadId}"
    const val ONBOARDING_PERMISSIONS = "onboarding_permissions"
    const val SCHEDULED_RULES = "scheduled_rules"
    const val INTEGRITY_VERIFICATION = "integrity_verification/{downloadId}"
    const val DIAGNOSTICS_VIEWER = "diagnostics_viewer"

    fun detail(downloadId: String) = "download_detail/$downloadId"
    fun authVault(host: String, downloadId: String = "none") = "auth_vault/${java.net.URLEncoder.encode(host, "UTF-8")}/$downloadId"
    fun bearerHeaders(host: String, downloadId: String = "none") = "bearer_headers/${java.net.URLEncoder.encode(host, "UTF-8")}/$downloadId"
    fun storageConflict(downloadId: String) = "storage_conflict/$downloadId"
    fun integrity(downloadId: String) = "integrity_verification/$downloadId"
}
