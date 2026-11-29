package fairshare.bootstrap

import org.springframework.beans.factory.BeanRegistrar
import org.springframework.beans.factory.BeanRegistry
import org.springframework.core.env.Environment
import java.time.Clock

internal class ClockConfiguration : BeanRegistrar {
    override fun register(registry: BeanRegistry, env: Environment) {
        registry.registerBean("clock", Clock::class.java) { bean ->
            bean.supplier { Clock.systemUTC() }
        }
    }
}
