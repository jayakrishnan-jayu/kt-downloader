import download.DownloadContext
import download.DownloadController
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.http.Url
import org.slf4j.LoggerFactory

suspend fun main() {
    val client = HttpClient(CIO)
    val response: HttpResponse = client.get("https://ktor.io")
    println(response.status)
    client.close()
    val log = LoggerFactory.getLogger("MainKt")

    val controller = DownloadController(
        client = client,
        logger = log,
        ctx = DownloadContext(
            Url("https://ktor.io"),
            supportsRanges = true,
            fileName = "download",
            fileSize = 1024
        ),

        )
    controller.start()

}