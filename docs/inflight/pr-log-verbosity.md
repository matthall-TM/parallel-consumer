# Log verbosity: bounded lines for dropped batches and user-function failures (#169, #170)

Branch `fix/log-verbosity-batch`. Fixes #169 (upstream #631) and #170 (upstream #640) - the same
complaint in two classes: a log line interpolated a whole record batch, so it grew with
`max.poll.records` and log tooling truncated away the part that identified the event.

## What a future session needs to know, that `gh` and `git log` will not say

- **Written from scratch, not cherry-picked.** Upstream has two unmerged PRs for this
  (upstream #918 for `RemovedPartitionState`, upstream #919 for the user-function error line). They
  were read but not taken: they predate the internals reshaped on this fork, and the fork wanted one
  shared summariser rather than two ad-hoc format strings. Mapping lives in
  `src/docs/development/upstream-map.yaml` under `upstream-pr-log-noise` - not here.
- **Two new shared pieces - reuse them, do not re-invent.**
  - `io.confluent.csid.utils.RecordBatchSummary` (main) renders a batch as a *bounded* line:
    topic-partition, record count, offset range, and at most `MAX_PARTITIONS_LISTED` partitions named
    before the rest are collapsed to a count. Any new log line that wants to describe a batch should
    go through it. Full object dumps belong at `DEBUG`, which is where both call sites now put them.
  - `io.confluent.csid.utils.LogCapture` (test) attaches an appender to one class's logger, raises
    its level for the duration and restores it. It exists because "this line must stay short" is only
    true until someone interpolates a collection into it again, and only a test that reads the
    emitted line notices. `AmbientProbeExtensionTest` was moved onto it (it had the same code inline).
- **Collision surface is deliberately tiny.** `AbstractParallelEoSStreamProcessor.java` is also
  touched by #29, #31, #51 and #57, so the change there is two lines (a `.summariseForLog()` call and
  a `DEBUG` line); the logic lives in `PollContextInternal` and `RecordBatchSummary` instead.
- **`LogCapture` exists twice, on purpose - do not merge both.** `fix/155-load-factor-noise` (#201)
  independently added a near-identical `io.confluent.csid.utils.LogCapture`. Neither copy is on
  master, so neither PR can reconcile it against the other. **Whichever of #201 and #203 merges
  second deletes its own copy and uses the one already on master**, keeping whichever of the two
  APIs the surviving call sites need. Also recorded in `pr-blockers-and-collisions.md` on #201's
  branch. The duplicate-code gate will not catch this: it diffs each PR against master, where
  neither copy exists yet.
- **`UserFunctionFailureLoggingTest` must stay `@Isolated`.** It raises the level of a JVM-shared
  logger. Without isolation it read other tests' lines *and* flooded the timing-sensitive shutdown
  tests with DEBUG, failing `closeAfterSingleMessageShouldBeEventBasedFast` and
  `queuedMessagesNotProcessedOrCommittedIfSubmittedDuringShutdown` - the belt-and-braces filter on
  this test's own unique `INPUT_TOPIC` handles the reading half, but only `@Isolated` stops the
  flooding half. If those two tests ever go intermittent again, suspect this first.
