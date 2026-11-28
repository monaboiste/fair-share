package fairshare.application.groups

import org.springframework.transaction.support.TransactionSynchronizationManager

internal fun rejectAmbientTransaction() {
    check(!TransactionSynchronizationManager.isActualTransactionActive()) {
        "Group operations require entry outside an ambient transaction"
    }
}
