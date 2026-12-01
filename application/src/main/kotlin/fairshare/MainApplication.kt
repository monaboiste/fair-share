package fairshare

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication(proxyBeanMethods = false)
public class MainApplication

@Suppress("SpreadOperator")
public fun main(args: Array<String>) {
    runApplication<MainApplication>(*args)
}
