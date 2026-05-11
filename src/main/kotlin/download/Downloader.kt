package download

import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import kotlin.text.contains
import kotlin.text.toLongOrNull

class Downloader(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val logger = LoggerFactory.getLogger(Downloader::class.java)
    private val parts = 8

    suspend fun download(url: Url): Result<File, DownloadError> {
        val ctx = when (val result = resolveUrl(url)) {
            is Result.Err -> {
                return Err(ResolveFailed(result.error))
            }

            is Result.Ok -> result.value
        }

        val file = try {
            createDownloadFile(
                directory = File("downloads"),
                fileName = ctx.fileName,
            )
        } catch (e: IOException) {
            logger.error("Failed to create file", e)
            return Err(FileCreationFailed(e))
        }


        if (!ctx.supportsRanges) {
            logger.info("range downloads not supported, downloading over a single connection")
            downloadSingle(url = url, file = file)
            Ok(file)
        }
        logger.info("downloading concurrently")
        downloadConcurrent(file = file, ctx = ctx)
        return Ok(file)
    }

    fun resolveUrl(url: Url): Result<DownloadContext, ResolveError> {
        logger.debug("Resolving {}", url)

        val request = Request.Builder().url(url.toString()).head().build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                return Err(HttpNotOkError(response.code.toString()))
            }

            val fileSize =
                response.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: return Err(MissingContentLength(url))
            val supportsRanges =
                response.headers[HttpHeaders.AcceptRanges]?.contains("bytes", ignoreCase = true) == true
            val contentDisposition = response.headers[HttpHeaders.ContentDisposition]
            val fileName =
                contentDisposition
                    ?.let(::parseContentDisposition)
                //TODO: Improve this
                    ?: parseFileNameFromUrl(url)

            return Ok(
                DownloadContext(
                    url = url,
                    fileSize = fileSize,
                    supportsRanges = supportsRanges,
                    fileName = fileName,
                )
            )
        }
    }

    suspend fun downloadConcurrent(file: File, ctx: DownloadContext) = coroutineScope {


        // Preallocate file
        RandomAccessFile(file, "rw").setLength(ctx.fileSize)

        val channel = FileChannel.open(
            file.toPath(),
            StandardOpenOption.WRITE,
            StandardOpenOption.READ
        )
        val chunkSize = ctx.fileSize / parts

        val jobs = (0 until parts).map { index ->

            launch(Dispatchers.IO) {

                val start = index * chunkSize

                val end = if (index == parts - 1) {
                    ctx.fileSize - 1
                } else {
                    start + chunkSize - 1
                }

                downloadChunk(url = ctx.url, channel, start, end)
            }
        }
        logger.info("waiting for coroutines to end")
        jobs.joinAll()

        channel.close()

        println("Done")
    }

    private fun downloadChunk(
        url: Url,
        channel: FileChannel,
        start: Long,
        end: Long,
    ) {
        logger.info("downloading chunk {}-{}", start, end)

        val request = Request.Builder()
            .url(url.toString())
            .header("Range", "bytes=$start-$end")
            .build()

        client.newCall(request).execute().use { response ->

            if (response.code != 206) {
                error("Server ignored range request")
            }

            val input = response.body.byteStream()

            val buffer = ByteArray(1024 * 1024)

            var position = start

            while (true) {

                val read = input.read(buffer)

                if (read == -1) break

                val byteBuffer =
                    ByteBuffer.wrap(buffer, 0, read)

                while (byteBuffer.hasRemaining()) {
                    position += channel.write(
                        byteBuffer,
                        position
                    )
                }
            }
        }
    }


    fun downloadSingle(url: Url, file: File): Result<Unit, DownloadError> {

        val request = Request.Builder()
            .url(url.toString())
            .build()

        client.newCall(request).execute().use { response ->

            if (!response.isSuccessful) {
                return Err(DownloadFailed(response.code.toString()))
            }

            val body = response.body

            // Ensure parent dirs exist
            file.parentFile?.mkdirs()

            body.byteStream().use { input ->
                file.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
        return Ok(Unit)
    }

    fun createDownloadFile(
        directory: File,
        fileName: String,
    ): File {
        val initialFile = File(directory, fileName)

        val targetFile =
            if (!initialFile.exists()) {
                initialFile
            } else {
                val baseName = initialFile.nameWithoutExtension

                val extension =
                    initialFile.extension
                        .takeIf { it.isNotBlank() }
                        ?.let { ".$it" }
                        ?: ""

                val timestamp = System.currentTimeMillis()

                File(
                    directory,
                    "${baseName}_$timestamp$extension"
                )
            }

        logger.trace("Creating download file at {}", targetFile.path)

        targetFile.parentFile?.mkdirs()

        if (!targetFile.exists()) {
            targetFile.createNewFile()
        }

        return targetFile
    }

    private fun parseContentDisposition(contentDisposition: String): String? {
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