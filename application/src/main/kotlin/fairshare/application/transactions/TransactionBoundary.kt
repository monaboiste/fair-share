package fairshare.application.transactions

import org.springframework.transaction.support.TransactionSynchronizationManager

internal fun rejectAmbientTransaction() {
    check(!TransactionSynchronizationManager.isActualTransactionActive()) {
        "Application operations require entry outside an ambient transaction"
    }
}
