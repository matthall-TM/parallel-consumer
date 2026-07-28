# Post-merge runbook — PR #57 (PCMetrics leak #859 + #893/#905 cherry-picks)

One-off steps to run **after #57 merges to master**. The comment bodies below are the
exact, reviewed text to post - drafted rather than run blind through
`scripts/upstream-backlink.sh`. This file is temporary: delete it once done (the
durable record is the `forwarded:` URLs in `upstream-map.yaml`; per AGENTS.md any
stragglers are swept at the next major release).

Every comment is a plain cross-repo reference (**not** a close request), one per item.

**Safe to re-run.** Each post is idempotent: every body carries a hidden marker
(`<!-- pc-backlink:NNN -->`), and the poster below skips a target that already has its
marker - so an accidental second run posts nothing.

## 1. Post the backlinks (idempotent)

Paste the whole block into a shell (needs `gh auth`). Re-running is safe - it skips
anything already posted.

```bash
UP=confluentinc/parallel-consumer

# Post only if our hidden marker isn't already on the target. Body on stdin.
post_if_absent() {   # $1=issue|pr  $2=number  $3=marker
  if gh "$1" view "$2" --repo "$UP" --json comments --jq '.comments[].body' 2>/dev/null \
       | grep -qF "$3"; then
    echo "SKIP #$2 - already backlinked ($3)"
  else
    gh "$1" comment "$2" --repo "$UP" --body-file -
    echo "POSTED #$2"
  fi
}

# --- #859 : the leak (issue) — primary ---
post_if_absent issue 859 '<!-- pc-backlink:859 -->' <<'EOF'
Cross-posting for anyone tracking this leak. The root cause is that `PCMetrics.registeredMeters` was a `List` that accumulated a duplicate `Meter.Id` on every registration (frequent - e.g. every offset commit), even for identical tags, so it grew without bound.

#892 (merged here) reduced one source of that churn - it stopped `OffsetMapCodecManager` being re-instantiated every commit - but the tracking `List` itself still grew.

A maintained community fork fixes the root cause (`List` -> `LinkedHashSet`, plus a synchronized removal that prunes the set) and also caches the `OffsetMapCodecManager` on the partition-assignment path: PR astubbs/parallel-consumer#57 at https://github.com/astubbs/parallel-consumer.

Posting for discoverability - a reference, not a request to close anything.

<!-- pc-backlink:859 -->
EOF

# --- #893 : offset accuracy (upstream PR we cherry-picked) ---
post_if_absent pr 893 '<!-- pc-backlink:893 -->' <<'EOF'
Thanks for this fix. We've cherry-picked it into a maintained community fork of parallel-consumer (upstream is effectively archived) - it ships in astubbs/parallel-consumer#57, so anyone hitting the offset-reset-on-rebalance issue can pick it up there. Cross-posting for visibility; a reference, not a close request.

<!-- pc-backlink:893 -->
EOF

# --- #905 : max-queued-records-per-shard metric (upstream PR we cherry-picked) ---
post_if_absent pr 905 '<!-- pc-backlink:905 -->' <<'EOF'
Thanks for this metric. We've cherry-picked it into a maintained community fork of parallel-consumer (upstream is effectively archived) - it ships in astubbs/parallel-consumer#57. Cross-posting for visibility; a reference, not a close request.

<!-- pc-backlink:905 -->
EOF
```

## 2. Update the tracking manifest (`src/docs/development/upstream-map.yaml`)

One small follow-up PR to master:
- Flip `fork.status` `pr-open` → `merged` and drop the "Merge fork PR #57" todo for
  `bug-859-pcmetrics-leak`, `cherry-pick-893-offset-reset`, `cherry-pick-905-max-shard-metric`.
- Paste each posted comment URL into that entry's `forwarded:` (the second durable
  record alongside the on-comment marker).

## 3. Optional / do not do

- **#233** is only *partially* addressed (one throwaway `OffsetMapCodecManager` site
  removed). Do **not** comment that it's fixed. No post needed.
- **#777 / #843** (rebalance duplicate processing) are helped by #893 - a
  "fix available in the fork" note is possible later, lower priority.
