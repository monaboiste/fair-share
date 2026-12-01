package fairshare.infrastructure.persistence.sqlite

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.springframework.jdbc.datasource.DelegatingDataSource
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Statement
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource
import kotlin.time.Duration.Companion.seconds

private const val TIMEOUT_SECONDS = 10L

internal class ConnectionRendezvous(parties: Int) {
    private val peers = CyclicBarrier(parties)

    fun wrap(source: DataSource): DataSource = object : DelegatingDataSource(source) {
        override fun getConnection(): Connection {
            peers.await(TIMEOUT_SECONDS, SECONDS)
            return source.connection
        }
    }
}

internal class PausedSnapshotDataSource(private val source: DataSource) : DelegatingDataSource(source) {
    private val paused = AtomicBoolean()
    private val snapshotStarted = CountDownLatch(1)
    private val resume = CountDownLatch(1)
    private val queries = AtomicInteger()

    val queryCount: Int get() = queries.get()

    suspend fun <T> readAcrossCommit(read: () -> T, commit: (pauseReaderAtFirstRow: () -> Unit) -> Unit): T =
        withTimeout(TIMEOUT_SECONDS.seconds) {
            val reading = async(
                Dispatchers.IO,
                start = CoroutineStart.LAZY,
            ) {
                read()
            }

            try {
                withContext(Dispatchers.IO) {
                    commit {
                        reading.start()
                        check(snapshotStarted.await(TIMEOUT_SECONDS, SECONDS)) {
                            "Reader did not reach its first row"
                        }
                    }
                }
            } finally {
                resume.countDown()
            }

            reading.await()
        }

    override fun getConnection(): Connection {
        val connection = source.connection
        return object : Connection by connection {
            override fun createStatement(): Statement {
                val statement = connection.createStatement()
                return object : Statement by statement {
                    @Suppress("SqlSourceToSinkFlow")
                    override fun executeQuery(sql: String): ResultSet = track(statement.executeQuery(sql))
                }
            }

            override fun prepareStatement(sql: String): PreparedStatement {
                @Suppress("SqlSourceToSinkFlow")
                val statement = connection.prepareStatement(sql)
                return object : PreparedStatement by statement {
                    override fun executeQuery(): ResultSet = track(statement.executeQuery())
                }
            }
        }
    }

    private fun track(rows: ResultSet): ResultSet {
        queries.incrementAndGet()
        @Suppress("JavaDefaultMethodsNotOverriddenByDelegation")
        return object : ResultSet by rows {
            override fun next(): Boolean {
                val hasNext = rows.next()
                if (hasNext && paused.compareAndSet(false, true)) {
                    snapshotStarted.countDown()
                    check(resume.await(TIMEOUT_SECONDS, SECONDS)) { "Writer did not finish before resuming the read" }
                }
                return hasNext
            }
        }
    }
}
