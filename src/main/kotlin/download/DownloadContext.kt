package download

import io.ktor.http.Url

data class DownloadContext (
    val url: Url,
    val supportsRanges: Boolean,
    val fileName: String,
    val fileSize: Long,
)

