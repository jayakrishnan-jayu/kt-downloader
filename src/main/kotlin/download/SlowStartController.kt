package download

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SlowStartController(
    val maxConnections: Int = 8,
) {
    val mutex = Mutex()

    // total number of connection
    private var totalLaunched = 0

    // total number of connections
    // that needs to connected in the current batch
    private var batchPending = 0

    // connections that have started in the current batch
    // this will reset to 0 on every new batch
    private var batchReady = 0

    // batch size from [1, 2, 4, 8...., maxConnections]
    private var nextBatchSize = 1
    val channel: Channel<Unit> = Channel(1)


    private fun triggerExpansion() {
        channel.trySend(Unit)
    }

    // called by the connection when it receives a response
    suspend fun onConnectSuccess() {
        return mutex.withLock {
            batchReady++

            // only trigger the next expansion until all the
            // connections are successfull in the current batch
            if (batchReady >= batchPending) {
                triggerExpansion()
            }
        }
    }


    // called by the connection when it receives a response
    suspend fun onConnectFailed() {
        mutex.withLock {
            if (batchPending > 0) {
                batchPending--
            }

            // All remaining pending connections resolved
            if (batchPending == 0) {
                triggerExpansion()
            }
        }
    }

    // number of connections that is added
    suspend fun addConnections(count: Int) {
        mutex.withLock {
            totalLaunched += count

            batchPending = count
            batchReady = 0

            // exponential growth: 1,2,4,8...
            println("updaing nextBatchSize from $nextBatchSize")
            nextBatchSize *= 2
            println("to $nextBatchSize")
        }
    }


    suspend fun getNextBatchSize(): Int {
        return mutex.withLock {
            val remaining = maxConnections - totalLaunched
            if (remaining <= 0) {
                return 0
            }
            var newBatchSize = nextBatchSize

            if (newBatchSize > remaining) {
                newBatchSize = remaining
            }

            newBatchSize
        }
    }

}