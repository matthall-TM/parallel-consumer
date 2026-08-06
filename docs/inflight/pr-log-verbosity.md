# Log verbosity: bounded lines for dropped batches and user-function failures (astubbs#169, astubbs#170)

Branch `fix/log-verbosity-batch`. Fixes astubbs#169 (confluentinc#631) and astubbs#170
(confluentinc#640) - the same complaint in two classes: a log line interpolated a whole record batch,
so it grew with `max.poll.records` and log tooling truncated away the part that identified the event.

## What a future session needs to know, that `gh` and `git log` will not say

- **Written from scratch, not cherry-picked.** Upstream has two unmerged PRs for this
  (confluentinc#918 for `RemovedPartitionState`, confluentinc#919 for the user-function error line). They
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
  touched by astubbs#29, astubbs#31, astubbs#51 and astubbs#57, so the change there is two lines (a
  `.summariseForLog()` call and a `DEBUG` line); the logic lives in `PollContextInternal` and
  `RecordBatchSummary` instead.
- **The `LogCapture` overlap with astubbs#201 is one-directional, not two copies of a class.**
  This branch adds the only `io.confluent.csid.utils.LogCapture` that exists;
  `fix/155-load-factor-noise` has *the same logic inline and private to*
  `LoadFactorCeilingReportingTest`, and no class of that name. So there is no symmetric "both delete
  their copy": whichever order they land in, **the one thing to do is convert that inline block in
  `LoadFactorCeilingReportingTest` onto the shared `LogCapture`** - if this branch lands first,
  astubbs#201 does it on rebase; if astubbs#201 lands first, it is a follow-up here. Nothing on this
  branch needs deleting either way, and no duplicate class can reach master.
  `pr-blockers-and-collisions.md` states this correctly ("the same logic inline"); earlier drafts of
  *this* PR's description did not, and read as though astubbs#201 carried a rival class.
  Note the duplicate-code gate cannot see any of this: it diffs each PR against master, where
  neither the class nor the inline block exists yet.
- **Anything using `LogCapture` is touching a JVM-shared logger, and the suite runs concurrently**
  (`junit-platform.properties` sets `parallel.mode.default=concurrent`). Two distinct hazards, and
  they need different fixes - do not assume one implies the other:
  - *Reading someone else's lines.* Fixed by filtering captured lines on a topic name unique to the
    test. Both capture sites do this (`UserFunctionFailureLoggingTest` on `INPUT_TOPIC`,
    `RemovedPartitionStateTest` on its own randomised topic). It is what lets those tests keep exact
    counts (`hasSize(1)`) instead of relaxing to "at least one".
  - *Flooding everyone else with DEBUG.* Only `@Isolated` fixes this, and only
    `UserFunctionFailureLoggingTest` needs it - it holds the capture open across an `await()`, so the
    window is seconds wide. `RemovedPartitionStateTest`'s window is a single synchronous call.
  Without the `@Isolated`, `closeAfterSingleMessageShouldBeEventBasedFast` and
  `queuedMessagesNotProcessedOrCommittedIfSubmittedDuringShutdown` failed. If those two go
  intermittent again, suspect this first.
