package fairshare

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication(proxyBeanMethods = false)
internal class MainApplication

@Suppress("SpreadOperator")
internal fun main(args: Array<String>) {
    runApplication<MainApplication>(*args)
}
