# Automated PR reviewer - gaps that affect what you can trust

- **A green `review` check can mean the reviewer never ran.** `claude-code-action` refuses to run when
  the workflow file differs from the default-branch copy, and reports that skip as **success**. So any
  PR editing `claude-code-review.yml` - or a workflow it validates - gets a green review check that
  verified nothing. Correct behaviour on the action's part, invisible unless you read the job log.
  **Do not read a green `review` check as "reviewed" on a workflow-touching PR.**
- **A red `claude-review` used to mean the reviewer ran fine - FIXED in cb8b1182, guarded by
  `bin/check-shell-sigpipe.sh`.** Kept here because the shape recurs and the symptom points away from
  the cause. `check-review-posted.sh` piped comment bodies into `grep -q` under `set -o pipefail`:
  `grep` exits at the match, the writer takes `EPIPE` on its unwritten remainder, and `pipefail`
  promotes that to the pipeline's status - so **finding the review is what failed the check**. The
  trigger is not payload size but **how much follows the match**, since only that has to fit the
  64 KiB pipe buffer. Measured against the gate before the fix: `65000 bytes after -> PASS`,
  `66000 -> FAIL`, `500 KB with the match at the end -> PASS`. astubbs#204 showed both ends - red at
  137 KB with the review 2nd of 5 behind the file-similarity report, then green at a *larger* 149 KB
  once the newest review landed at the end with 4 KB behind it. So it was **positional and
  intermittent, not size-monotonic**, which is why a single green run never proved the gate sound.
  The tell was `printf: write error: Broken pipe` above the error, and the error text misattributed
  it to the workflow-validation guard above. Lesson that outlives the fix: `writer | grep -q` under
  `pipefail` inverts its own answer, `shellcheck` does not catch it, and small fixtures never
  reproduce it - which is what the CI guard now exists to prevent.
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
