package fairshare.infrastructure.persistence.sqlite.config

import fairshare.infrastructure.persistence.sqlite.events.TestJdbcResources
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe
import org.springframework.jdbc.datasource.ConnectionHolder
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.sqlite.SQLiteDataSource

class SqliteTransactionManagerTest :
    ExpectSpec({
        expect("starting a transaction does not adopt or replace an externally bound connection") {
            val source = TestJdbcResources(SQLiteDataSource().apply { url = "jdbc:sqlite::memory:" })
            val transactions = SqliteConfiguration().run { transactionTemplate(transactionManager(source)) }

            source.connection.use { connection ->
                val holder = ConnectionHolder(connection)
                TransactionSynchronizationManager.bindResource(source, holder)
                try {
                    val failure = shouldThrow<IllegalStateException> {
                        transactions.executeWithoutResult { error("The write callback must not run") }
                    }
                    failure.message shouldBe "A new SQLite transaction requires an unbound connection"
                    TransactionSynchronizationManager.getResource(source) shouldBe holder
                    connection.autoCommit shouldBe true
                    source.openedCount shouldBe 1
                } finally {
                    TransactionSynchronizationManager.unbindResource(source)
                }
            }

            source.allClosed shouldBe true
        }
    })
