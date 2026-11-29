package fairshare.bootstrap

import fairshare.application.commands.groups.CreateGroup
import fairshare.application.commands.groups.CreateGroupCommand
import fairshare.application.queries.groups.GetGroup
import fairshare.domain.groups.DisplayName
import fairshare.domain.money.Currency
import fairshare.infrastructure.persistence.PersistenceTestDatabase
import io.kotest.core.extensions.ApplyExtension
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContext
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.support.TransactionTemplate
import javax.sql.DataSource

@SpringBootTest(properties = ["management.defaults.metrics.export.enabled=false"])
@ApplyExtension(SpringExtension::class)
class ApplicationContextTest : ExpectSpec() {

    @Autowired
    private lateinit var context: ApplicationContext

    init {
        expect("JDBC and transaction beans are singletons wired to the same data source") {
            val dataSource = context.getBeansOfType(DataSource::class.java).values.single()
            val jdbc = context.getBeansOfType(NamedParameterJdbcTemplate::class.java).values.single()
            val transactionManager = context.getBeansOfType(DataSourceTransactionManager::class.java).values.single()
            val transactionTemplate = context.getBeansOfType(TransactionTemplate::class.java).values.single()

            context.getBean("namedParameterJdbcTemplate") shouldBeSameInstanceAs jdbc
            context.getBean("transactionManager") shouldBeSameInstanceAs transactionManager
            context.getBean("transactionTemplate") shouldBeSameInstanceAs transactionTemplate

            jdbc.jdbcTemplate.dataSource shouldBeSameInstanceAs dataSource
            transactionManager.dataSource shouldBeSameInstanceAs dataSource
            transactionTemplate.transactionManager shouldBeSameInstanceAs transactionManager
        }

        expect("the production Group use cases can create and read a Group through the configured database") {
            val create = context.getBean(CreateGroup::class.java)
            val get = context.getBean(GetGroup::class.java)

            val created = create(CreateGroupCommand(DisplayName("Weekend trip"), Currency.of("PLN")))

            get(created.groupId) shouldBe created
        }

        afterSpec { database.close() }
    }

    companion object {
        private val database = PersistenceTestDatabase()

        @JvmStatic
        @DynamicPropertySource
        fun persistenceProperties(registry: DynamicPropertyRegistry) {
            database.properties.forEach { (name, value) ->
                registry.add(name) { value }
            }
        }
    }
}
