package fairshare.application.transactions

import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus

/** Records physical transaction attempts without a backing resource, optionally failing commit or rollback. */
class RecordingTransactionManager(
    private val commitFailure: RuntimeException? = null,
    private val rollbackFailure: RuntimeException? = null,
) : AbstractPlatformTransactionManager() {
    /** A transaction operation attempted by the manager. */
    enum class Operation {
        BEGIN,
        COMMIT,
        ROLLBACK,
    }

    private val recordedOperations = mutableListOf<Operation>()

    /** A snapshot of the attempted operations in call order. */
    val operations: List<Operation> get() = recordedOperations.toList()

    override fun doGetTransaction(): Any = Any()

    override fun doBegin(transaction: Any, definition: TransactionDefinition) {
        recordedOperations += Operation.BEGIN
    }

    override fun doCommit(status: DefaultTransactionStatus) {
        recordedOperations += Operation.COMMIT
        commitFailure?.let { throw it }
    }

    override fun doRollback(status: DefaultTransactionStatus) {
        recordedOperations += Operation.ROLLBACK
        rollbackFailure?.let { throw it }
    }
}
