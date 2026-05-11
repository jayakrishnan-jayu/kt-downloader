import download.Downloader
import io.ktor.http.Url
import kotlin.time.measureTime

suspend fun main() {

    val dl = Downloader()
    val time = measureTime {
        dl.download(
            url = Url("http://localhost:8080/measurements_lite.txt")
        )
    }
    println(time)
}