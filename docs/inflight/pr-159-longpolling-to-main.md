# `LongPollingMockConsumer` moved to the main artefact (#159 / upstream #526)

PR #202, branch `refactor/159-longpolling-to-main`. What a reviewer/next session cannot get from `gh`
or the diff.

## #40 is queued behind this, deliberately

Fork **#40** (dedupe the `MockConsumer*` tests) was held until this lands, because both touch
`MockConsumerTest`, `MockConsumerCommitTimeoutTest`, `MockConsumerEarlyCloseTest` and
`MockConsumerSaslAuthenticationTest`. This branch turned out to need **no source edits at all** in
those four (the FQN is unchanged - see below), so the collision never materialised. **Unblock #40 the
moment #202 merges.**

## The package was deliberately NOT changed

The class stayed `io.confluent.csid.utils.LongPollingMockConsumer`; only the source root moved
(`src/test/java` -> `src/main/java`). Reasoning, so nobody re-litigates it from scratch:

- `io.confluent.csid.utils` is **already a main-artefact package** - ten public classes
  (`Range`, `JavaUtils`, `TimeUtils`, ...) already ship in the main jar. Moving this class in does not
  promote an internal-only package to public; that ship sailed.
- Keeping the FQN makes the downstream migration a **pom edit with no code change** - drop the
  `<classifier>tests</classifier>` dependency, keep the import. That is the entire point of upstream
  #526, so making people also rewrite imports would undercut it.
- A better-named home (`io.confluent.parallelconsumer.testing`, or a separate
  `parallel-consumer-test-support` module in the Kafka-Streams `kafka-streams-test-utils` mould) is
  genuinely the more honest structure - but a **package restructure is already queued for the next
  major** (design ref upstream #271, `docs/refactoring.md`). Introducing a new public package now, and
  moving it again at the restructure, is two migrations for downstream users instead of one. Recorded
  in the breaking-change queue instead.

## This does NOT eliminate the test-jar dependency

Upstream #162 / #861 are cited on #159 as consequences of the test-jar, and this move is a
prerequisite, **not a fix**. Every module that consumes core's `tests` classifier still needs it for
`KafkaTestUtils`, `AbstractParallelEoSStreamProcessorTestBase` and `LongPollingMockConsumerSubject`,
which stay in test sources (`LongPollingMockConsumerSubject` is Truth-generator glue and pulls in
`com.google.truth`, a test-scope dependency - moving it would promote Truth to compile scope, which is
a real cost to every downstream user and was rejected). The README's "`mvn compile` fails, use
`mvn test-compile`" note therefore still stands and was left alone.

If someone wants to actually close #162/#861, the remaining question is `KafkaTestUtils` - it is the
next-largest reason the classifier is still there, and unlike the Truth subject it has no
test-scope-only dependencies.

## SpotBugs will report one "new" finding, and it is a false positive

`NN_NAKED_NOTIFY` (Medium) on `LongPollingMockConsumer.wakeup()`. The code is unchanged - SpotBugs
only analyses **main** sources, so the finding is newly *visible*, not newly *introduced*. It is
wrong: the state guarding the wait loop **is** mutated immediately before `notifyAll()`, but as an
`AtomicBoolean`, which SpotBugs does not count as a field write.

The tidy fix is to demote `statePretendingToLongPoll` to a plain `boolean` (every read and write
already happens under `this`, so the `AtomicBoolean` is redundant and misleading). It was **not** done
here on purpose: this PR needs to be reviewable as a pure relocation, and rewriting the wait/notify
state of the mock consumer that every unit test depends on, in the same change, would make any later
flake ambiguous between the two. Queued in `docs/refactoring.md`.
