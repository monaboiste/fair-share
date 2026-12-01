package fairshare.infrastructure.persistence

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar

@TestConfiguration(proxyBeanMethods = false)
internal class PersistenceTestConfiguration {
    @Bean(destroyMethod = "close")
    fun persistenceTestDatabase(): PersistenceTestDatabase = PersistenceTestDatabase()

    @Bean
    fun persistenceProperties(database: PersistenceTestDatabase): DynamicPropertyRegistrar =
        DynamicPropertyRegistrar { registry ->
            database.properties.forEach { (name, value) ->
                registry.add(name) { value }
            }
        }
}
