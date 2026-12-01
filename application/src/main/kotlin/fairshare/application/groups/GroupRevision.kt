package fairshare.application.groups

/** The strictly positive revision of an existing Group. */
@JvmInline
public value class GroupRevision(public val value: Long) {
    init {
        require(value > 0L) { "Group revision must be positive" }
    }
}
