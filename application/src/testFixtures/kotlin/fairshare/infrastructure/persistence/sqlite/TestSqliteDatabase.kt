package fairshare.infrastructure.persistence.sqlite
import fairshare.infrastructure.persistence.sqlite.config.SqliteConfiguration
import fairshare.infrastructure.persistence.sqlite.config.SqliteProperties
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteDataSource
import java.io.File
import javax.sql.DataSource

internal class TestSqliteDatabase(
    databaseFile: File,
    busyTimeoutMillis: Int = 5_000,
    journalMode: SQLiteConfig.JournalMode = SQLiteConfig.JournalMode.WAL,
) {
    private val configuration = SqliteConfiguration()
    private val properties = SqliteProperties(
        jdbcUrl = "jdbc:sqlite:${databaseFile.absolutePath}",
        busyTimeoutMillis = busyTimeoutMillis,
        synchronous = SQLiteConfig.SynchronousMode.FULL,
    )
    val dataSource: DataSource

    init {
        val migrationConfig = SQLiteConfig().apply { setJournalMode(journalMode) }
        SqliteEventSchema.initialize(SQLiteDataSource(migrationConfig).apply { url = properties.jdbcUrl })
        dataSource = newDataSource()
    }

    fun newDataSource(): DataSource = configuration.dataSource(properties)

    fun jdbc(source: DataSource = dataSource): NamedParameterJdbcTemplate =
        configuration.namedParameterJdbcTemplate(source)

    fun transactions(source: DataSource = dataSource): TransactionTemplate =
        configuration.transactionTemplate(configuration.transactionManager(source))

    fun initializeSchema() = SqliteEventSchema.initialize(dataSource)

    fun executeSql(vararg commands: String) {
        dataSource.connection.use { connection ->
            connection.createStatement().use { statement ->
                @Suppress("SqlSourceToSinkFlow")
                commands.forEach { statement.execute(it) }
            }
        }
    }
}
