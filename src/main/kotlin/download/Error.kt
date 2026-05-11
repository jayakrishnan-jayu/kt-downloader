package download

import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import java.io.IOException

sealed class DownloadError(message: String) : Exception(message)

sealed class ResolveError(
    message: String,
) : DownloadError(message)

class MissingContentLength(url: Url) : ResolveError("Missing content length for url: $url")
class HeadRequestError(error: Exception) : ResolveError("Head request error: $error")
class HttpNotOkError(status: String) : ResolveError("Head request status not OK error: status-$status")


data class ResolveFailed(
    val error: ResolveError
) : DownloadError(message = "Resolve failed: ${error.message}")

data class FileCreationFailed(
    val exception: IOException
) : DownloadError(message = "IO Exception: ${exception} ")


data class DownloadFailed(
    val issue: String
) : DownloadError(
    message = "Download failed: ${issue}",
)

data class ChunkDownloadFailed(
    val start: Long,
    val end: Long,
    val exception: Throwable
) : DownloadError(
    message = "Chunk download failed for range [$start-$end]: ${exception.message}",
)

data class FileChannelError(
    val exception: IOException
) : DownloadError(
    message = "File channel error: ${exception.message}",
)