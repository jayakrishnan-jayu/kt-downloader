package old

import download.DownloadContext
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.Logger
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

// ConnectionWorker works on assigned chunks
// It holds a reference to the
enum class ConnectionState {
    Idle,
    Connecting,
    Downloading,
    Completed,
    Failed
}

data class Chunk(
    val start: Long,
    var end: Long,
    var downloaded: Long = 0L,
) {
    fun remaining() = end - start + 1 - downloaded
}

enum class ControllerState {
    SlowStart,
    Steady,
    Completed
}

data class ConnectionWorker(
    val id: Int,
    val chunk: Chunk,
) {
    var state: ConnectionState = ConnectionState.Idle
}


class DownloadController(
    private val client: HttpClient,
    private val logger: Logger,
    private val ctx: DownloadContext,
    private val file: File,
) {
    //    private val fileMutex = Mutex()
    private val connMutex = Mutex()
    private val workers = mutableListOf<ConnectionWorker>()
    private val workerJobs = mutableListOf<Job>()
    private val slowStartController = SlowStartController(maxConnections = 8)

    @Volatile
    private var controllerState = ControllerState.SlowStart

    suspend fun start() = coroutineScope {
        logger.info("Starting download")

        RandomAccessFile(file, "rw").setLength(ctx.fileSize)


        val channel = FileChannel.open(
            file.toPath(),
            StandardOpenOption.WRITE,
            StandardOpenOption.READ
        )

        addConnections(channel)

        while (isActive) {
            if (checkCompletion()) {
                logger.info("all chunks completed")
                setState(ControllerState.Completed)
                waitForCompletion()
                break
            }

            slowStartController.channel.receive()
            logger.info("got slowStart add connection signal")

            addConnections(channel)

            if (getState() == ControllerState.Steady) {
                logger.info("controller reached steady state")
                waitForCompletion()
                break
            }
        }
    }

    private suspend fun checkCompletion(): Boolean {
        return connMutex.withLock {
            workers.isNotEmpty() &&
                    workers.all { it.state == ConnectionState.Completed }
        }
    }

    private suspend fun waitForCompletion() {
        logger.info("waiting for workers completion")

        val jobs = connMutex.withLock {
            workerJobs.toList()
        }

        jobs.joinAll()

        logger.info("all workers completed")
    }


    private fun getState(): ControllerState {
        return controllerState
    }

    private fun setState(state: ControllerState) {
        controllerState = state
    }

    private suspend fun CoroutineScope.addConnections(channel: FileChannel) {
        val batchSize = slowStartController.getNextBatchSize()
        if (batchSize == 0) {
            logger.info("maximum connections reached, can't add new connections")
            setState(ControllerState.Steady)
            return
        }


        connMutex.lock()
        // fresh start
        logger.info("workers count {}", workers.size)
        if (workers.isEmpty()) {
            val worker = ConnectionWorker(
                0,
                chunk = Chunk(0, ctx.fileSize - 1),
            )
            workers.add(worker)
            logger.info("new workers count {}", workers.size)
            connMutex.unlock()
            slowStartController.addConnections(1)
            launchWorker(worker, channel)
            return
        }
        logger.info("deploying {} more connections", batchSize)
        val newWorkers = ArrayList<ConnectionWorker>()
        for (i in 0 until batchSize) {
            var maxRemainingWorker: ConnectionWorker? = null
            var maxRemainingWork: Long = 0
            for (worker in workers) {
                if (worker.state == ConnectionState.Completed || worker.state == ConnectionState.Failed) {
                    continue
                }
                val remaining = worker.chunk.remaining()
                if (remaining > maxRemainingWork && remaining > 1024 * 1024) {
                    maxRemainingWork = remaining
                    maxRemainingWorker = worker
                }
            }

            if (maxRemainingWorker == null) {
                logger.info("no more work to split")
                break
            }

            val splitPoint = maxRemainingWorker.chunk.end - (maxRemainingWorker.chunk.remaining() / 2)
            val newChunk = Chunk(splitPoint + 1, maxRemainingWorker.chunk.end)
            maxRemainingWorker.chunk.end = splitPoint
            val worker = ConnectionWorker(
                id = workers.size,
                chunk = newChunk,
            )
            workers.add(worker)
            newWorkers.add(worker)
        }
        connMutex.unlock()

        if (newWorkers.isEmpty()) {
            logger.info("no new workers")
            setState(ControllerState.Steady)
            return
        }

        logger.info("new workers count {}, batch count {}", newWorkers.size, batchSize)
        slowStartController.addConnections(newWorkers.size)
        for (worker in newWorkers) {
            launchWorker(worker, channel)
        }
    }

    private fun CoroutineScope.launchWorker(
        worker: ConnectionWorker,
        channel: FileChannel,
    ) {
        val job = launch(Dispatchers.IO) {
            runWorker(worker, channel)
        }


        launch {
            connMutex.withLock {
                workerJobs.add(job)
            }
        }
    }

    private suspend fun runWorker(
        worker: ConnectionWorker,
        channel: FileChannel,
    ) {
        logger.info("Starting as a worker ${worker.id} | (${worker.chunk.start}, ${worker.chunk.end})")
        connMutex.withLock {
            worker.state = ConnectionState.Connecting
        }

        while (true) {
            download(worker, channel)
            break
        }
    }

    private suspend fun download(worker: ConnectionWorker, fileChannel: FileChannel) {
        connMutex.lock()
        val start = worker.chunk.start + worker.chunk.downloaded
        val end = worker.chunk.end
        connMutex.unlock()
        //        start request

        val buffer = ByteArray(1024 * 64)

        val request = client.prepareGet(ctx.url) {
            header(
                HttpHeaders.Range,
                "bytes=${start}-${end}"
            )
        }.execute {

                response ->
            val channel = response.bodyAsChannel()
            connMutex.withLock {
                worker.state = ConnectionState.Downloading
            }
            slowStartController.onConnectSuccess()

            while (!channel.isClosedForRead) {
                //read data
                var read = channel.readAvailable(buffer, 0, buffer.size)

                if (read == -1) {
                    logger.info("Check for errors")
                    break
                }

                connMutex.lock()
                val remaining = worker.chunk.remaining()
                if (remaining <= 0) {
                    worker.state = ConnectionState.Completed
                    connMutex.unlock()
                    // completely downloaded
                    break
                }

                //update read bytes (n) if remaining is lesser to avoid rewriting same content
                if (remaining < read) {
                    read = remaining.toInt()
                }

                val offset = worker.chunk.start + worker.chunk.downloaded
                connMutex.unlock()


//                fileMutex.withLock {
//                    raf.seek(offset)
//                    raf.write(buffer, 0, read)
//                }
                val byteBuffer =
                    ByteBuffer.wrap(buffer, 0, read)

                fileChannel.write(byteBuffer, offset)


                connMutex.withLock {
                    worker.chunk.downloaded += read
                }
            }
        }


    }

}
