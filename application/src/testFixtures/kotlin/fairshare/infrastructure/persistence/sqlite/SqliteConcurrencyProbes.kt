package fairshare.infrastructure.persistence.sqlite

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Statement
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

private const val TIMEOUT_SECONDS = 10L

internal class ConnectionRendezvous(parties: Int) {
    private val peers = CyclicBarrier(parties)

    fun wrap(source: DataSource): DataSource = object : DataSource by source {
        override fun getConnection(): Connection {
            peers.await(TIMEOUT_SECONDS, SECONDS)
            return source.connection
        }
    }
}

internal class PausedSnapshotDataSource(private val source: DataSource) : DataSource by source {
    private val paused = AtomicBoolean()
    private val snapshotStarted = CountDownLatch(1)
    private val resume = CountDownLatch(1)
    private val queries = AtomicInteger()

    val queryCount: Int get() = queries.get()

    fun <T> readAcrossCommit(read: () -> T, commit: (pauseReaderAtFirstRow: () -> Unit) -> Unit): T =
        Executors.newSingleThreadExecutor().use { executor ->
            val result = FutureTask<T> { read() }
            try {
                commit {
                    executor.execute(result)
                    check(snapshotStarted.await(TIMEOUT_SECONDS, SECONDS)) { "Reader did not reach its first row" }
                }
            } finally {
                resume.countDown()
            }
            result.get(TIMEOUT_SECONDS, SECONDS)
        }

    override fun getConnection(): Connection {
        val connection = source.connection
        return object : Connection by connection {
            override fun createStatement(): Statement {
                val statement = connection.createStatement()
                return object : Statement by statement {
                    override fun executeQuery(sql: String): ResultSet = track(statement.executeQuery(sql))
                }
            }

            override fun prepareStatement(sql: String): PreparedStatement {
                val statement = connection.prepareStatement(sql)
                return object : PreparedStatement by statement {
                    override fun executeQuery(): ResultSet = track(statement.executeQuery())
                }
            }
        }
    }

    private fun track(rows: ResultSet): ResultSet {
        queries.incrementAndGet()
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
