import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import org.slf4j.LoggerFactory

suspend fun main() {
    val client = HttpClient(CIO)
    val response: HttpResponse = client.get("https://ktor.io")
    println(response.status)
    client.close()
     val log = LoggerFactory.getLogger("MainKt")

}