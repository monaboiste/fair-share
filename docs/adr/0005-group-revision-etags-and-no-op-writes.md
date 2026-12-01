# Use Group revision ETags and avoid writes for no-ops

Keep HTTP validators in the REST adapter. One shared codec encodes the canonical Group ID and positive `StreamRevision`
in a quoted, versioned strong ETag (`"g2.<base64url-id>.<revision>"`). One canonical encoding per pair keeps tags stable
across instances and restarts without keys or persisted tokens. Clients echo tags verbatim; they are not credentials.
Change the tag version if Group HTTP representation changes would otherwise make the same strong tag identify different
representation data at the same revision. The move from Jackson output to stored JSON uses `g2` because escaping can
change the response bytes at the same revision; previous `g1` validators do not match.

`POST /groups` returns `201 Created` with the Group ID and `Location`, without a representation or an ETag. Clients
follow `Location` with GET to obtain the representation and its validator.

Require a single supported strong `If-Match` on existing-Group writes. Validate request structure and intrinsic inputs
before testing the match. A recognized tag for another Group never satisfies the precondition, even if its numeric
revision matches. Zero is not a valid expected revision for an existing Group. Application still verifies history and
checks the expected revision before invoking the aggregate's business operation, and a nonempty batch must pass the
conditional append. Use standard MVC revalidation for `GET /groups/{groupId}` only after the query checks the current
committed view. Do not use the validator to bypass a fresh read or suppress consistency failures.

Setting the same Settlement currency is a no-op and raises no events, including after the currency is locked. After
verifying the loaded snapshot and expected revision, application drains an empty list and completes without an append,
view update, event metadata, write transaction, or retry. No extra revision read or lock is needed: a competing write
may commit a later revision, even before the no-op response is sent. Both requests can succeed, but only the write
commits. This keeps history and revisions tied to recorded facts. An already stale request still fails.

Future existing-Group mutations will define their own minimal success outcomes. Their exact contracts are deferred; they
need not return a full aggregate snapshot to construct an HTTP response.

Decision: [HTTP adapter conventions and Group revisions](https://github.com/monaboiste/fair-share/issues/33).
