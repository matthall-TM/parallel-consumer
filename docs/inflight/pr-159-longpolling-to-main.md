# `LongPollingMockConsumer` moved to the main artefact (#159 / upstream #526)

PR #202, branch `refactor/159-longpolling-to-main`. Only what a reviewer or next session cannot get
from `gh pr view 202` or the diff - the decisions and the collision state. The durable reasoning
lives in `docs/refactoring.md` (the rehome and the SpotBugs item) and in
`src/docs/development/upstream-map.yaml` (`issue-526-longpolling-to-main`); this file goes away when
#202 does.

## Collision with #40: never materialised, and #40 no longer waits

Fork **#40** (dedupe the `MockConsumer*` tests) was originally held behind this, because both looked
like they would touch `MockConsumerTest`, `MockConsumerCommitTimeoutTest`,
`MockConsumerEarlyCloseTest` and `MockConsumerSaslAuthenticationTest`. This branch turned out to need
**no source edits at all** in those four - the FQN did not change - so the collision never happened
and #40 was unblocked early: it is **PR #206** (`refactor/40-mockconsumer-test-dedup`), open now.

The two branches therefore overlap only in `docs/`, not in code. Ordinary merge conflicts between
them are expected and should be resolved normally; neither is waiting on the other.

## Decisions taken, so they are not re-litigated

- **The package deliberately did not change** - still `io.confluent.csid.utils`, only the source root
  moved. Keeping the FQN is what makes the downstream migration a pom edit with *no code change*,
  which is the entire point of upstream #526. `io.confluent.csid.utils` already ships ten public
  classes in the main jar, so nothing internal-only was promoted. A better home
  (`io.confluent.parallelconsumer.testing`, or a `parallel-consumer-test-support` module) is real but
  is queued to ride along with the upstream #271 package restructure - moving it twice would migrate
  the same users twice. Full entry in `docs/refactoring.md`'s breaking-change queue.
- **The `NN_NAKED_NOTIFY` SpotBugs finding is a false positive and was left alone.** The code is
  unchanged; SpotBugs only analyses main sources, so it is newly *visible*, not newly *introduced*.
  Deliberately not fixed here so this PR stays reviewable as a pure relocation. Full entry, including
  the actual fix, in `docs/refactoring.md`.

## This does NOT eliminate the test-jar dependency

Upstream #162 / #861 are cited on #159 as consequences of the test-jar, and this move is a
prerequisite, **not a fix**. Every module that consumes core's `tests` classifier still needs it for
`KafkaTestUtils`, `AbstractParallelEoSStreamProcessorTestBase` and `LongPollingMockConsumerSubject`.
That last one is the binding constraint: it is Truth-generator glue extending
`com.google.common.truth.Subject`, so moving it would promote `com.google.truth` from `test` to
`compile` for every downstream user - exactly the cost this change was careful not to incur, so it
was rejected. The README's "`mvn compile` fails, use `mvn test-compile`" note therefore still stands
and was left alone.

If someone wants to actually close #162/#861, the remaining question is `KafkaTestUtils` - it is the
next-largest reason the classifier is still there, and unlike the Truth subject it has no
test-scope-only dependencies.
