package download

import io.ktor.http.HttpStatusCode
import io.ktor.http.Url

sealed interface Error

sealed class DownloadClientError(message: String): Exception(message)

sealed class ResolveError(
    message: String,
) : DownloadClientError(message)

class MissingContentLength(url: Url): ResolveError("Missing content length for url: $url")
class HeadRequestError(error: Exception): ResolveError("Head request error: $error")
class HttpNotOkError(status: HttpStatusCode): ResolveError("Head request status not OK error: $status")

