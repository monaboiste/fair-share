package fairshare.bootstrap

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Import

@SpringBootApplication(proxyBeanMethods = false)
@Import(ClockConfiguration::class)
class MainApplication

@Suppress("SpreadOperator")
fun main(args: Array<String>) {
    runApplication<MainApplication>(*args)
}
