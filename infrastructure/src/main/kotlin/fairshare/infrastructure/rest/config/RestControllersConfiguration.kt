package fairshare.infrastructure.rest.config

import fairshare.infrastructure.rest.error.ProblemDocumentationController
import fairshare.infrastructure.rest.error.RestExceptionHandler
import fairshare.infrastructure.rest.example.ExampleController
import fairshare.infrastructure.rest.groups.GroupController
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

@Configuration(proxyBeanMethods = false)
@Import(
    GroupController::class,
    ExampleController::class,
    ProblemDocumentationController::class,
    RestExceptionHandler::class,
)
internal class RestControllersConfiguration
