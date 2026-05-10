package download

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.head
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.decodeURLPart
import org.slf4j.Logger





class DownloadClient(
    val logger: Logger,
    private val client: HttpClient,
) {
    suspend fun download(url: Url) {
        val ctx = resolveUrl(url)
//        when (ctx) {
//            is MissingContentLength -> {}
//            is HeadRequestError -> {}
//            else -> ctx
//        }
    }

    suspend fun resolveUrl(url: Url ): DownloadContext {
        logger.trace("Resolving {}", url)
        val response = try {
            client.head(url)
        } catch (e: Exception) {
            throw HeadRequestError(e)
        }

        if (response.status != HttpStatusCode.OK) {
            //TODO: handle possible 2xx status codes
            // especially redirects, wait after
            throw HttpNotOkError(response.status)
        }

        logger.debug("Status {}",response.status)
        response.body<Unit>()

        val fileSize = response.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: throw MissingContentLength(url)
        val supportsRanges = response.headers[HttpHeaders.AcceptRanges]?.contains("bytes", ignoreCase = true) == true
        val contentDisposition = response.headers[HttpHeaders.ContentDisposition]
        val fileName =
            contentDisposition
                ?.let(::parseContentDisposition)
                //TODO: Improve this
                ?: parseFileNameFromUrl(url)

        return DownloadContext(
            url = url,
            fileSize = fileSize,
            supportsRanges = supportsRanges,
            fileName = fileName,
        )

    }

    private fun parseContentDisposition(contentDisposition: String) : String? {
        val filenameStarMatch =
            Regex("""filename\*\s*=\s*([^']*)''([^;]+)""")
                .find(contentDisposition)

        if (filenameStarMatch != null) {
            val encodedFileName = filenameStarMatch.groupValues[2]

            return encodedFileName.decodeURLPart()
        }

        val filenameMatch =
            Regex("""filename\s*=\s*"?(.*?)"?(\s*;|$)""")
                .find(contentDisposition)

        return filenameMatch
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun parseFileNameFromUrl(
        url: Url,
        default: String = "download",
    ): String {
        val path = url.encodedPath

        if (path.isBlank() || path == "/") {
            return default
        }

        val fileName =
            path.substringAfterLast('/')
                .decodeURLPart()
                .trim()

        return fileName.takeIf { it.isNotBlank() }
            ?: default
    }

}