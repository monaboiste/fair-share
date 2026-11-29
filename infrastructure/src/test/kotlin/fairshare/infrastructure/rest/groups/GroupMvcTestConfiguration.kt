package fairshare.infrastructure.rest.groups

import fairshare.infrastructure.rest.config.RestControllersConfiguration
import fairshare.infrastructure.rest.config.RestJsonConfiguration
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.context.annotation.Import

@SpringBootConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import(RestControllersConfiguration::class, RestJsonConfiguration::class)
internal class GroupMvcTestConfiguration
