package fairshare.bootstrap

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration(proxyBeanMethods = false)
internal class ClockConfiguration {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
