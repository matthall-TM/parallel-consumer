# Automated PR reviewer - gaps that affect what you can trust

- **A green `review` check can mean the reviewer never ran.** `claude-code-action` refuses to run when
  the workflow file differs from the default-branch copy, and reports that skip as **success**. So any
  PR editing `claude-code-review.yml` - or a workflow it validates - gets a green review check that
  verified nothing. Correct behaviour on the action's part, invisible unless you read the job log.
  **Do not read a green `review` check as "reviewed" on a workflow-touching PR.**
- **And a red `claude-review` check can mean the reviewer ran fine.** `bin/check-review-posted.sh:94`
  pipes the comment bodies into `grep -q` under `set -o pipefail`. `grep -q` exits on the first match,
  `printf` takes `EPIPE` on its unwritten remainder, and `pipefail` propagates that as the pipeline's
  status - so **finding the review early is what makes the check fail**. Deterministic on the 64 KiB
  pipe buffer; measured on #204 (137 KB of comments, review present and correctly cited):
  `65536 bytes -> PASS`, `70000 bytes -> FAIL`. The tell in the job log is
  `printf: write error: Broken pipe` immediately above the error. Two things follow: the failure mode
  is **backwards** (it fires when the reviewer works *and* the PR is busy - an unreviewed PR has a
  small payload and `grep` reading to EOF, so no `EPIPE`), and it **gets worse over a PR's life**, as
  comment payloads only grow. The error text also misattributes it to the workflow-validation guard
  above, which sends you looking at a `.github/` diff that does not exist. Fix is to drop the pipe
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
