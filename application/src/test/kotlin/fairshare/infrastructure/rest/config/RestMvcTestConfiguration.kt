package fairshare.infrastructure.rest.config

import fairshare.infrastructure.rest.error.RestExceptionHandler
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Import

@TestConfiguration(proxyBeanMethods = false)
@Import(
    RestConversionConfiguration::class,
    RestJsonConfiguration::class,
    RestExceptionHandler::class,
)
internal class RestMvcTestConfiguration
