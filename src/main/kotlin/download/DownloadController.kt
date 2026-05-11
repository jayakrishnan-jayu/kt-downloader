package download

import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.Logger
import java.io.RandomAccessFile
import java.util.Arrays
import kotlin.math.log
import kotlin.time.Duration.Companion.milliseconds

// ConnectionWorker works on assigned chunks
// It holds a reference to the
enum class ConnectionState {
    Idle,
    Connecting,
    Downloading,
    Completed,
    Failed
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
//    private val file: RandomAccessFile,
) {
    private val fileMutex = Mutex()
    private val fileTest = Array<Int>(1024) { 0 }
    private val connMutex = Mutex()
    private val workers = mutableListOf<ConnectionWorker>()
    private val workerJobs = mutableListOf<Job>()
    private val slowStartController = SlowStartController(maxConnections = 8)

    @Volatile
    private var controllerState = ControllerState.SlowStart

    suspend fun start() = coroutineScope {
        logger.info("Starting download")


        addConnections()

        while (isActive) {
            if (checkCompletion()) {
                logger.info("all chunks completed")
                setState(ControllerState.Completed)
                waitForCompletion()
                break
            }

            addConnections()


            slowStartController.channel.receive()
            logger.info("got slowStart add connection signal")

            addConnections()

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
        logger.info("{}", fileTest)
    }


    private fun getState(): ControllerState {
        return controllerState
    }

    private fun setState(state: ControllerState) {
        controllerState = state
    }

    private suspend fun CoroutineScope.addConnections() {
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
            launchWorker(worker)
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
                if (remaining > maxRemainingWork) {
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

        logger.info("new workers count {}, batch count {}", newWorkers.size, batchSize)
        slowStartController.addConnections(newWorkers.size)
        for (worker in newWorkers) {
            launchWorker(worker)
        }
    }

    private fun CoroutineScope.launchWorker(
        worker: ConnectionWorker
    ) {
        val job = launch(Dispatchers.IO) {
            runWorker(worker)
        }

        launch {
            connMutex.withLock {
                workerJobs.add(job)
            }
        }
    }

    private suspend fun runWorker(
        worker: ConnectionWorker
    ) {
        logger.info("Starting as a worker ${worker.id} | (${worker.chunk.start}, ${worker.chunk.end})")
        connMutex.withLock {
            worker.state = ConnectionState.Connecting
        }


        while (true) {
            download(worker)
            break
        }
    }

    private suspend fun download(worker: ConnectionWorker) {
        connMutex.lock()
        val start = worker.chunk.start + worker.chunk.downloaded
        val end = worker.chunk.end
        connMutex.unlock()
        //        start request

        delay(100.milliseconds)

        connMutex.withLock {
            worker.state = ConnectionState.Downloading
        }
        slowStartController.onConnectSuccess()

        while (true) {
            delay(100.milliseconds)
            //read data

//            logger.info("reading 2 bytes ${worker.id}")

            connMutex.lock()
            val remaining = worker.chunk.remaining()

            if (remaining <= 0) {
                worker.state = ConnectionState.Completed
                connMutex.unlock()
                // completely downloaded
                return
            }
            //update read bytes (n) if remaining is lesser to avoid rewriting same content

            val offset = worker.chunk.start + worker.chunk.downloaded
            logger.info("writing at $offset bytes ${worker.id}")
            connMutex.unlock()
            val bytesToWrite = minOf(2L, remaining)
            fileMutex.withLock {
                repeat(bytesToWrite.toInt()) { index ->
                    fileTest[(offset + index).toInt()] += 1
                }

            }
            connMutex.withLock {
                worker.chunk.downloaded += bytesToWrite

            }
        }


    }

}
