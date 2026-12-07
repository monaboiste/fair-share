package fairshare.infrastructure.rest.error

import fairshare.infrastructure.rest.error.model.ProblemType

/** A request rejected by the REST adapter before invoking an application use case. */
internal class RequestProblemException(val type: ProblemType) : RuntimeException(type.title)
