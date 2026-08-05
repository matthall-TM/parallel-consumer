# Automated PR reviewer - gaps that affect what you can trust

- **A green `review` check can mean the reviewer never ran.** `claude-code-action` refuses to run when
  the workflow file differs from the default-branch copy, and reports that skip as **success**. So any
  PR editing `claude-code-review.yml` - or a workflow it validates - gets a green review check that
  verified nothing. Correct behaviour on the action's part, invisible unless you read the job log.
  **Do not read a green `review` check as "reviewed" on a workflow-touching PR.**
- **And a red `claude-review` check can mean the reviewer ran fine.** `bin/check-review-posted.sh:94`
  pipes the comment bodies into `grep -q` under `set -o pipefail`. `grep -q` exits on the first match,
  `printf` takes `EPIPE` on its unwritten remainder, and `pipefail` propagates that as the pipeline's
  status - so **finding the review early is what makes the check fail**. The trigger is not the size
  of the payload but **how much of it follows the match**: `grep` stops there, and whatever `printf`
  still has to write must fit the 64 KiB pipe buffer or it blocks and then takes `EPIPE`. Measured
  against the gate directly:

  | bytes after the match | result |
  |---|---|
  | 65000 | PASS |
  | 66000 | **FAIL** |
  | 200000 | **FAIL** |
  | 500 KB payload, match at the end | PASS |

  Both observed on #204 with the review present and correctly cited throughout: it failed when the
  reviewer's comment sat 2nd of 5 with the ~130 KB file-similarity report behind it, and passed on the
  next run once the newest review comment landed at the end (149 KB total, only 4 KB after the match).
  The tell in the job log is `printf: write error: Broken pipe` immediately above the error.

  So the failure is **positional and intermittent, not size-monotonic** - it fires when a review lands
  early in a comment list that has bulky bot reports after it, which is the normal shape whenever the
  reviewer's own comment is *edited in place* rather than appended. Do not read a single green run as
  the gate being sound. The error text also misattributes it to the workflow-validation guard above,
  which sends you looking at a `.github/` diff that does not exist. Fix is to drop the pipe
  (`grep -qE … <<<"$comment_bodies"`); it needs its own PR, since a gate patched by the PR it is
  blocking certifies nothing.
- **Credential exposure is unresolved, not cleared.** The review job runs PR-authored Maven/test code
  in the same job that holds `secrets.CLAUDE_CODE_OAUTH_TOKEN`, with `pull-requests: write`. Bounded by
  fork PRs not receiving secrets (same-repo, push-access only), which is not an answer to the actual
  question. Needs confirmation from the action's docs or maintainers about token scrubbing before it
  spawns Bash subprocesses. Until then: trusted authors only. (`pull-requests: write` may also be
  droppable back to `read` if the action posts via its own app token.)
- **Two grants still missing:** `actionlint`, so the reviewer cannot lint workflow PRs - it said so
  itself on #102, and it ships on `ubuntu-latest` with `.github/actionlint.yaml` already present; and
  `bin/todo-index.sh`, whose script merged with #103 while the grant did not follow. Land both in a
  **non-workflow** PR, or the validation skip above means they are never exercised.
- **`bin/ci-integration-test.sh` is granted but unproven** against the 30-minute cap - Testcontainers
  on a 2-core hosted runner is slow, and an overrun looks like a timeout rather than a
  misconfiguration. Also unverified whether Docker works inside the action's sandbox at all.
