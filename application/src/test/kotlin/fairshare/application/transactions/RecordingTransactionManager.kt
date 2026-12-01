package fairshare.application.transactions

import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus

internal class RecordingTransactionManager(
    private val commitFailure: RuntimeException? = null,
    private val rollbackFailure: RuntimeException? = null,
    private val onOperation: (Operation) -> Unit = {},
) : AbstractPlatformTransactionManager() {
    enum class Operation {
        BEGIN,
        COMMIT,
        ROLLBACK,
    }

    private val recordedOperations = mutableListOf<Operation>()
    val operations: List<Operation> get() = recordedOperations.toList()

    override fun doGetTransaction(): Any = Any()

    override fun doBegin(transaction: Any, definition: TransactionDefinition) {
        record(Operation.BEGIN)
    }

    override fun doCommit(status: DefaultTransactionStatus) {
        record(Operation.COMMIT)
        commitFailure?.let { throw it }
    }

    override fun doRollback(status: DefaultTransactionStatus) {
        record(Operation.ROLLBACK)
        rollbackFailure?.let { throw it }
    }

    private fun record(operation: Operation) {
        recordedOperations += operation
        onOperation(operation)
    }
}
