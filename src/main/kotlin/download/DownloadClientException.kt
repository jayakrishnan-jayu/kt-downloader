package download

import io.ktor.http.HttpStatusCode
import io.ktor.http.Url

sealed interface Result<out T, out E> {
    data class Ok<T>(val value: T) : Result<T, Nothing>
    data class Err<E>(val error: E) : Result<Nothing, E>
}

fun <T> Ok(value: T) = Result.Ok(value)
fun <E> Err(error: E) = Result.Err(error)


sealed class DownloadClientError(message: String): Exception(message)

sealed class ResolveError(
    message: String,
) : DownloadClientError(message)

class MissingContentLength(url: Url): ResolveError("Missing content length for url: $url")
class HeadRequestError(error: Exception): ResolveError("Head request error: $error")
class HttpNotOkError(status: HttpStatusCode): ResolveError("Head request status not OK error: $status")

