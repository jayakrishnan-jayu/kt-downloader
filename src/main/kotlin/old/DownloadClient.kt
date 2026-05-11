//package download
//
//import io.ktor.client.HttpClient
//import io.ktor.client.call.body
//import io.ktor.client.request.get
//import io.ktor.client.request.head
//import io.ktor.client.request.header
//import io.ktor.client.statement.bodyAsChannel
//import io.ktor.http.HttpHeaders
//import io.ktor.http.HttpStatusCode
//import io.ktor.http.Url
//import io.ktor.http.decodeURLPart
//import io.ktor.utils.io.readAvailable
//import org.slf4j.Logger
//import java.io.File
//import java.io.RandomAccessFile
//import kotlin.system.exitProcess
//
//data class Chunk(
//    val start: Long,
//    var end: Long,
//    var downloaded: Long = 0L,
//) {
//    fun remaining() = end - start + 1 - downloaded
//}
//
//class DownloadClient(
//    val logger: Logger,
//    private val client: HttpClient,
//) {
//    suspend fun download(url: Url): Result<File, DownloadClientError> {
//        val ctx = when (val result = resolveUrl(url)) {
//            is Result.Ok -> result.value
//            is Result.Err -> {
//                logger.error("Resolve error", result.error)
//                // TODO: handle retry for httpOkError
//                return Err(result.error)
//            }
//        }
//
//        if (!ctx.supportsRanges) {
//            logger.error("Non Range download not implemented yet")
//            exitProcess(1)
//        }
//
//        //TODO: improve file creation and error handling
//        val file = createDownloadFile(
//            directory = File("downloads"),
//            fileName = ctx.fileName,
//        )
//
//        val chunk = Chunk(
//            start = 0L,
//            end = ctx.fileSize - 1,
//            downloaded = 0L
//        )
//
//        val result = doRangedDownload(chunk, ctx, file)
//        if (result is Result.Err) {
//            logger.error("doRangedDownload error", result.error)
//            exitProcess(1)
//        }
//        return Ok(file)
//    }
//
//    suspend fun resolveUrl(url: Url): Result<DownloadContext, ResolveError> {
//        logger.trace("Resolving {}", url)
//        val response = try {
//            client.head(url)
//        } catch (e: Exception) {
//            return Err(HeadRequestError(e))
//        }
//
//        if (response.status != HttpStatusCode.OK) {
//            //TODO: handle possible 2xx status codes
//            // especially redirects, wait after
//            return Err(HttpNotOkError(response.status))
//        }
//
//        logger.debug("Status {}", response.status)
//
//        val fileSize =
//            response.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: return Err(MissingContentLength(url))
//        val supportsRanges = response.headers[HttpHeaders.AcceptRanges]?.contains("bytes", ignoreCase = true) == true
//        val contentDisposition = response.headers[HttpHeaders.ContentDisposition]
//        val fileName =
//            contentDisposition
//                ?.let(::parseContentDisposition)
//            //TODO: Improve this
//                ?: parseFileNameFromUrl(url)
//
//        return Ok(
//            DownloadContext(
//                url = url,
//                fileSize = fileSize,
//                supportsRanges = supportsRanges,
//                fileName = fileName,
//            )
//        )
//
//    }
//
//    private fun parseContentDisposition(contentDisposition: String): String? {
//        val filenameStarMatch =
//            Regex("""filename\*\s*=\s*([^']*)''([^;]+)""")
//                .find(contentDisposition)
//
//        if (filenameStarMatch != null) {
//            val encodedFileName = filenameStarMatch.groupValues[2]
//
//            return encodedFileName.decodeURLPart()
//        }
//
//        val filenameMatch =
//            Regex("""filename\s*=\s*"?(.*?)"?(\s*;|$)""")
//                .find(contentDisposition)
//
//        return filenameMatch
//            ?.groupValues
//            ?.get(1)
//            ?.trim()
//            ?.takeIf { it.isNotEmpty() }
//    }
//
//    private fun parseFileNameFromUrl(
//        url: Url,
//        default: String = "download",
//    ): String {
//        val path = url.encodedPath
//
//        if (path.isBlank() || path == "/") {
//            return default
//        }
//
//        val fileName =
//            path.substringAfterLast('/')
//                .decodeURLPart()
//                .trim()
//
//        return fileName.takeIf { it.isNotBlank() }
//            ?: default
//    }
//
//    fun createDownloadFile(
//        directory: File,
//        fileName: String,
//    ): File {
//        val initialFile = File(directory, fileName)
//
//        val targetFile =
//            if (!initialFile.exists()) {
//                initialFile
//            } else {
//                val baseName = initialFile.nameWithoutExtension
//
//                val extension =
//                    initialFile.extension
//                        .takeIf { it.isNotBlank() }
//                        ?.let { ".$it" }
//                        ?: ""
//
//                val timestamp = System.currentTimeMillis()
//
//                File(
//                    directory,
//                    "${baseName}_$timestamp$extension"
//                )
//            }
//
//        logger.trace("Creating download file at {}", targetFile.path)
//
//        targetFile.parentFile?.mkdirs()
//
//        if (!targetFile.exists()) {
//            targetFile.createNewFile()
//        }
//
//        return targetFile
//    }
//
//
//    private suspend fun doRangedDownload(
//        chunk: Chunk,
//        ctx: DownloadContext,
//        file: File,
//    ): Result<Long, DownloadClientError> {
//        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
//
//        val request = client.get(ctx.url) {
//            header(
//                HttpHeaders.Range,
//                "bytes=${chunk.start + chunk.downloaded}-${chunk.end}"
//            )
//        }
//
//        val channel = request.bodyAsChannel()
//
//        val file = RandomAccessFile(file, "rw")
//        file.setLength(ctx.fileSize)
//
//        file.use { raf ->
//
//            raf.seek(chunk.start + chunk.downloaded)
//
//            while (!channel.isClosedForRead) {
//                val read = channel.readAvailable(buffer, 0, buffer.size)
//
//                if (read == -1) break
//
//                raf.write(buffer, 0, read)
//
//                chunk.downloaded += read
//            }
//        }
//
//
//
//        logger.trace("Chunk complete: {}", chunk)
//        return Ok(chunk.downloaded)
//    }
//}
//
