package fairshare.infrastructure.rest.groups

/** A Group route matched, but its identifier cannot address a Group. */
internal class InvalidGroupPathException : RuntimeException("Noncanonical Group path identifier")
