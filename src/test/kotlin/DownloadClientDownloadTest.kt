import download.DownloadClient
import download.HttpNotOkError
import download.Result
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.http.Url
import io.ktor.server.application.install
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondFile
import io.ktor.server.routing.get
import io.ktor.server.plugins.autohead.*
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.routing.head
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import org.slf4j.LoggerFactory
import java.io.File
import java.lang.Thread.sleep
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.fail

class DownloadClientDownloadTest {
    private val logger =
        LoggerFactory.getLogger("DownloadClientDownloadTest")

    inline fun <T, E> Result<T, E>.expectOk(
        block: (T) -> Unit
    ) {
        when (this) {
            is Result.Ok -> block(value)
            is Result.Err -> fail("Expected Result.Ok but was Error: $error")
        }
    }

    inline fun <T, E> Result<T, E>.expectErr(
        block: (E) -> Unit
    ) {
        when (this) {
            is Result.Ok -> fail("Expected Result.Err but was Ok: $value")
            is Result.Err -> block(error)
        }
    }


        private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")

        file.inputStream().use { input ->
            val buffer = ByteArray(8 * 1024)
            var read: Int

            while (input.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }

        return digest.digest()
            .joinToString("") { "%02x".format(it) }
    }

    @Test
    fun `downloads file correctly with matching hash`(): Unit = runTest {

        val server = embeddedServer(Netty,host="127.0.0.1", port = 0) {
            install(AutoHeadResponse)
            install(PartialContent)
            routing {
                get("/file/measurement.txt") {
                    call.respondFile(File("src/test/resources/measurement.txt"))
                }
            }
        }.start(wait = false)

        val serverPort =
            server.engine.resolvedConnectors().first().port
        val httpClient = HttpClient(CIO)


        val url = Url("http://127.0.0.1:${serverPort}/file/measurement.txt")

        val downloadClient = DownloadClient(logger = logger, httpClient)

        downloadClient.download(url).expectOk {
            downloadedFile ->

            val expectedHash = sha256(File("src/test/resources/measurement.txt"))
            val actualHash = sha256(downloadedFile)

            assertEquals(expectedHash, actualHash)
            downloadedFile.delete()
        }



//        server.stop()
        server.stop(1000, 2000)
    }

}