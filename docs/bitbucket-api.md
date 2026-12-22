# Bitbucket Data Center API contract

Target: Bitbucket **Data Center 8.19.26**, REST API **1.0**. No Bitbucket Cloud `/2.0` endpoints or Cloud DTOs are used.

Official reference: https://developer.atlassian.com/server/bitbucket/rest/v819/

| Operation | GET path after the optional server context path | Query |
| --- | --- | --- |
| Validate authenticated session | `/rest/api/1.0/dashboard/pull-requests` | `start=0&limit=1` |
| Accessible projects | `/rest/api/1.0/projects` | `start`, `limit=25` |
| Repositories in project | `/rest/api/1.0/projects/{projectKey}/repos` | `start`, `limit=25` |
| Open PRs in repository | `/rest/api/1.0/projects/{projectKey}/repos/{repositorySlug}/pull-requests` | `state=OPEN`, `start`, `limit=25` |
| PR details | `/rest/api/1.0/projects/{projectKey}/repos/{repositorySlug}/pull-requests/{pullRequestId}` | none |
| Effective PR diff | `…/pull-requests/{pullRequestId}/diff` | `contextLines=3`, `withComments=false` |
| Mergeability | `…/pull-requests/{pullRequestId}/merge` | none |
| Branches | `…/repos/{repositorySlug}/branches` | `orderBy=ALPHABETICAL`, `start`, `limit=25` |
| Source directory/file | `…/repos/{repositorySlug}/browse/{path?}` | optional `at`, `start`, `limit=100` |
| Current username | `/plugins/servlet/applinks/whoami` | text response; same server context |
| Exact account/slug lookup | `/rest/api/1.0/users` | `filter`, `start`, `limit=100` |

Write endpoints after the optional context:

| Operation | Method and path | Request |
| --- | --- | --- |
| Review status | `PUT /rest/api/1.0/projects/{projectKey}/repos/{repositorySlug}/pull-requests/{id}/participants/{userSlug}` | JSON `status` and displayed source `lastReviewedCommit` |
| Immediate merge | `POST /rest/api/1.0/projects/{projectKey}/repos/{repositorySlug}/pull-requests/{id}/merge` | confirmed `version` query/body and JSON `autoMerge=false`; default server strategy |

`NEEDS_WORK` is the documented status displayed as Requested changes since Bitbucket 8.10. Review changes require REPO_READ and cannot be submitted by the PR author. Merge requires REPO_WRITE and passing all server checks. Usernames and user slugs are not interchangeable. The bundled AppLinks identity endpoint may be disabled by an administrator; review then fails explicitly without selecting another account.

The dashboard is used because it requires an authenticated user; an anonymously accessible projects response does not validate credentials. No project/repository administration permission is requested. Project and repository listings are filtered by the account's access; repository read permission is necessary for PR reads. User PATs use `Authorization: Bearer …`; username/password uses UTF-8 Basic authentication over HTTPS. Project/repository-level tokens are not the supported personal-session authentication type.

Data Center pagination is an object with `values`, `isLastPage`, and (when not last) `nextPageStart`. The server may clamp the requested limit and need not use a next offset equal to `start + values.size`. We use the server-provided cursor, stop on `isLastPage`, reject absent/non-advancing cursors and never load all pages automatically. Empty intermediate pages may still have a next cursor. `size`, `limit`, `start`, links and unrelated DTO fields can be ignored by this adapter.

Repositories contain a nested `project`. PRs contain `author.user`, `fromRef` / `toRef` with `displayId` and nested `repository`, and `reviewers[].user` / `status`. `description` may be absent/null; `reviewers` may be absent on minimal responses. Unknown fields are accepted; required identity fields and `isLastPage` are not silently fabricated. PR `version` is used for optimistic-concurrency merge operations.

401, 403 and 404 have distinct typed failures. Other non-2xx statuses are sanitized HTTP failures; 3xx and HTML login pages are rejected. There is no retry policy or cookie login. A valid HTTPS URL is required, without embedded user information, query or fragment. Segments are URL encoded, including slashes in repository identifiers. Standard certificate verification remains enabled.

## Verification boundary

The official v819 OpenAPI schema embedded in the Pull Requests reference was retrieved and inspected on 2026-12-12. Review status/body semantics, merge checks/version, diff hard caps, branches, browse and user slug lookup were cross-checked against it. Source/diff payloads and AppLinks identity availability still need disposable-server integration; documentation alone does not establish a live-server pass. Tests use fictional MockEngine fixtures. No corporate instance was contacted. See [workflow](pr-source.md) for action guards and verification boundaries.
