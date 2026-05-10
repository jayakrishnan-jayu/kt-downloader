import download.DownloadClient
import download.HttpNotOkError
import download.MissingContentLength
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadClientResolveUrlTest {

        private val logger =
                LoggerFactory.getLogger("DownloadClientTest")

        private fun createClient(
                headers: Headers,
        ): Pair<DownloadClient, MutableList<HttpRequestData>> {

                val requests = mutableListOf<HttpRequestData>()

                val engine = MockEngine { request ->
                        requests += request

                        respond(
                                content = "",
                                status = HttpStatusCode.OK,
                                headers = headers,
                        )
                }

                val client = HttpClient(engine)

                return Pair(
                        DownloadClient(
                                logger = logger,
                                client = client,
                        ),
                        requests,
                )
        }

        @Test
        fun `resolveUrl extracts filename from content disposition`(): Unit = runTest {
                val (downloadClient, _) = createClient(
                        Headers.build {
                                append(
                                        HttpHeaders.ContentDisposition,
                                        """attachment; filename="movie.mp4""""
                                )

                                append(
                                        HttpHeaders.ContentLength,
                                        "1024"
                                )

                                append(
                                        HttpHeaders.AcceptRanges,
                                        "bytes"
                                )
                        }
                )

                val ctx =
                        downloadClient.resolveUrl(
                                Url("https://example.com/download/movie.mp3")
                        )

                assertEquals("movie.mp4", ctx.fileName)
                assertEquals(1024L, ctx.fileSize)
                assertTrue(ctx.supportsRanges)
        }

        @Test
        fun `resolveUrl falls back to url filename`() = runTest {
                val (downloadClient, _) = createClient(
                        Headers.build {
                                append(
                                        HttpHeaders.ContentLength,
                                        "2048"
                                )
                        }
                )

                val ctx =
                        downloadClient.resolveUrl(
                                Url("https://example.com/files/archive.zip")
                        )

                assertEquals("archive.zip", ctx.fileName)
                assertEquals(2048L, ctx.fileSize)
                assertFalse(ctx.supportsRanges)
        }

        @Test
        fun `resolveUrl falls back to default filename`() = runTest {
                val (downloadClient, _) = createClient(
                        Headers.build {
                                append(
                                        HttpHeaders.ContentLength,
                                        "500"
                                )
                        }
                )

                val ctx =
                        downloadClient.resolveUrl(
                                Url("https://example.com/")
                        )

                assertEquals("download", ctx.fileName)
        }

        @Test
        fun `resolveUrl detects range support`() = runTest {
                val (downloadClient, _) = createClient(
                        Headers.build {
                                append(
                                        HttpHeaders.ContentLength,
                                        "100"
                                )

                                append(
                                        HttpHeaders.AcceptRanges,
                                        "bytes"
                                )
                        }
                )

                val ctx =
                        downloadClient.resolveUrl(
                                Url("https://example.com/file.bin")
                        )

                assertTrue(ctx.supportsRanges)
        }

        @Test
        fun `resolveUrl throws MissingContentLength`() = runTest {
                val (downloadClient, _) = createClient(
                        Headers.Empty
                )

                assertFailsWith<MissingContentLength> {
                        downloadClient.resolveUrl(
                                Url("https://example.com/file.bin")
                        )
                }
        }

        @Test
        fun `resolveUrl performs HEAD request`() = runTest {
                val (downloadClient, requests) = createClient(
                        Headers.build {
                                append(
                                        HttpHeaders.ContentLength,
                                        "100"
                                )
                        }
                )

                downloadClient.resolveUrl(
                        Url("https://example.com/file.bin")
                )

                assertEquals(
                        HttpMethod.Head,
                        requests.first().method
                )
        }

        @Test
        fun `resolveUrl decodes encoded filenames`() = runTest {
                val (downloadClient, _) = createClient(
                        Headers.build {
                                append(
                                        HttpHeaders.ContentLength,
                                        "100"
                                )
                        }
                )

                val ctx =
                        downloadClient.resolveUrl(
                                Url("https://example.com/hello%20world.txt")
                        )

                assertEquals(
                        "hello world.txt",
                        ctx.fileName
                )
        }

//        https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Content-Disposition
        @Test
        fun `resolveUrl parses RFC5987 filename`() = runTest {
                val (downloadClient, _) = createClient(
                        Headers.build {
                                append(
                                        HttpHeaders.ContentDisposition,
                                        "attachment; filename*=UTF-8''hello%20world.mp4"
                                )

                                append(
                                        HttpHeaders.ContentLength,
                                        "999"
                                )
                        }
                )

                val ctx =
                        downloadClient.resolveUrl(
                                Url("https://example.com/download")
                        )

                assertEquals(
                        "hello world.mp4",
                        ctx.fileName
                )
        }

        @Test
        fun `resolveUrl throws when HEAD request fails`() = runTest {
                val engine = MockEngine {
                        respondError(HttpStatusCode.InternalServerError)
                }

                val client = HttpClient(engine)

                val downloadClient = DownloadClient(
                        logger = LoggerFactory.getLogger("test"),
                        client = client,
                )

                assertFailsWith<HttpNotOkError> {
                        downloadClient.resolveUrl(
                                Url("https://example.com/file.bin")
                        )
                }
        }
}