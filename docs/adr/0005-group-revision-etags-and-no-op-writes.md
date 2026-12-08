# Use Group revision ETags and avoid writes for no-ops

Keep HTTP validators in the REST adapter. One shared codec encodes only the positive `StreamRevision` with a
representation version in a quoted strong ETag (`"g3.<revision>"`). The revision uses canonical positive decimal
notation. The resource URI identifies the Group; the ETag need not be unique across Groups. A tag from another Group
with the same revision is intentionally indistinguishable and can satisfy the precondition. This removes Group ID
encoding and scope checks without weakening optimistic concurrency control for the addressed Group.

Clients echo tags verbatim; they are not credentials. The canonical encoding keeps tags stable across instances and
restarts without keys or persisted tokens. Change the tag version if Group HTTP representation changes would otherwise
make the same strong tag identify different representation data at the same revision. The revision-only format uses
`g3`; previous `g1` and `g2` validators are unsupported.

`POST /groups` returns `201 Created` with the Group ID and `Location`, without a representation or an ETag. Clients
follow `Location` with GET to obtain the representation and its validator.

Require a single supported strong `If-Match` on existing-Group writes. A missing header returns `428 precondition-required`;
a malformed or unsupported header returns `400 invalid-request`. Validate request structure and intrinsic inputs before
testing the match. The adapter passes the addressed Group ID and the decoded positive expected revision separately to
application. Application reconstructs the Group and checks the expected revision before invoking the aggregate's business
operation, and a nonempty batch must pass the conditional append. Both revision mismatches return
`412 group-version-mismatch`. Zero is not a valid expected revision for an existing Group. Use standard MVC revalidation
for `GET /groups/{groupId}` only after the query checks the current committed view. Do not use the validator to bypass a
fresh read or suppress consistency failures.

Setting the same Settlement currency is a no-op and raises no events, including after the currency is locked. After
verifying the loaded snapshot and expected revision, application drains an empty list and completes without an append,
view update, event metadata, write transaction, or retry. No extra revision read or lock is needed: a competing write
may commit a later revision, even before the no-op response is sent. Both requests can succeed, but only the write
commits. This keeps history and revisions tied to recorded facts. An already stale request still fails.

`PATCH /groups/{groupId}/currency` returns `204 No Content` without a body or ETag for both a successful change and a
no-op. Clients use GET to obtain the current Group representation and validator. Future existing-Group mutations will
define their own minimal success outcomes; they need not return a full aggregate snapshot to construct an HTTP response.

Decision: [HTTP adapter conventions and Group revisions](https://github.com/monaboiste/fair-share/issues/33), amended
during [Settlement currency change implementation](https://github.com/monaboiste/fair-share/issues/44). The revision-only
format supersedes the earlier requirement to reject tags belonging to another Group; other precondition and no-op
semantics remain unchanged.
