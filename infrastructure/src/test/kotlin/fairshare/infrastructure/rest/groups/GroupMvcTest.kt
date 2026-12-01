package fairshare.infrastructure.rest.groups

import fairshare.infrastructure.persistence.PersistenceTestConfiguration
import fairshare.infrastructure.rest.config.GroupApplicationTestConfiguration
import fairshare.infrastructure.rest.config.RestMvcTestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.ContextConfiguration

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@WebMvcTest(
    controllers = [CreateGroupController::class, GetGroupController::class],
    properties = [
        "fair-share.rest.problem-origin=https://docs.example.org",
        "fair-share.persistence.sqlite.busy-timeout-millis=5000",
        "fair-share.persistence.sqlite.synchronous=FULL",
    ],
)
@ContextConfiguration(
    classes = [
        RestMvcTestConfiguration::class,
        GroupApplicationTestConfiguration::class,
        PersistenceTestConfiguration::class,
        CreateGroupController::class,
        GetGroupController::class,
    ],
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
internal annotation class GroupMvcTest
