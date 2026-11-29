package fairshare.infrastructure.persistence.sqlite.config

import fairshare.infrastructure.persistence.sqlite.events.GroupEventCodec
import fairshare.infrastructure.persistence.sqlite.events.SqliteEventStore
import fairshare.infrastructure.persistence.sqlite.groups.SqliteGroupViews
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteDataSource
import org.sqlite.SQLiteOpenMode
import javax.sql.DataSource

private const val EXPECTED_SCHEMA_VERSION = 3

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SqliteProperties::class)
internal class SqliteConfiguration {

    @Bean
    fun dataSource(properties: SqliteProperties): DataSource {
        val config = SQLiteConfig()
        config.resetOpenMode(SQLiteOpenMode.CREATE)
        config.enforceForeignKeys(true)
        config.setBusyTimeout(properties.busyTimeoutMillis)
        config.setSynchronous(properties.synchronous)

        val dataSource = SQLiteDataSource(config).apply {
            url = properties.jdbcUrl
        }
        JdbcTemplate(dataSource).queryForObject("PRAGMA user_version") { row, _ ->
            val version = row.getInt(1)
            check(version == EXPECTED_SCHEMA_VERSION) {
                "Incompatible SQLite schema version: expected $EXPECTED_SCHEMA_VERSION, found $version"
            }
        }
        return dataSource
    }

    @Bean
    fun namedParameterJdbcTemplate(dataSource: DataSource): NamedParameterJdbcTemplate =
        NamedParameterJdbcTemplate(dataSource)

    @Bean
    fun eventStore(jdbc: NamedParameterJdbcTemplate): SqliteEventStore = SqliteEventStore(jdbc, GroupEventCodec)

    @Bean
    fun groupViews(jdbc: NamedParameterJdbcTemplate): SqliteGroupViews = SqliteGroupViews(jdbc)

    @Bean
    fun transactionManager(dataSource: DataSource): DataSourceTransactionManager = SqliteTransactionManager(dataSource)

    @Bean
    fun transactionTemplate(transactionManager: DataSourceTransactionManager): TransactionTemplate =
        TransactionTemplate(transactionManager)
}
