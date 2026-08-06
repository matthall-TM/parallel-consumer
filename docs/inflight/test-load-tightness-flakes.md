# Load-tightness flake family (undiagnosed)

Shared signature: a **fast-failing** assertion or timeout under heavy contention, passing in isolation
or on rerun. Roster and rates from the 20-run fork16 acceptance hunt on #80's branch (2026-07-30);
baseline for comparison is 15/20 runs fully clean, zero stall-class failures.

| Test | Rate | Symptom |
|------|------|---------|
| `MultiInstanceMetricsTest.sameRegistryCanBeReusedAfterPcInstanceClosed` | 0/20 hunt, ~1/104 on CI | 1-2s produce/commit lock timeouts |
| `TransactionTimeoutsTest.produceTimeout` | 1/20 + 1 highcpu | tight produce-timeout assertion |
| `LoadTest` | 1/20 | 60s throughput awaits |
| `DbTest` | 2/20 | postgres container start under contention |
| `KafkaSanityTests`, `TransactionMarkersTest` | singles | residual, uncategorised |
| `PartitionStateCommittedOffsetIT.committedOffsetRemoved[3] none` | 1 sighting (2026-08-05) | `RebalanceInProgressException` out of the test's own setup |
| `TransactionTimeoutsTest.commitTimeout[2]` | 1 sighting (2026-08-06, astubbs#204) | incompletes `[8]` where the parameter pins `[8, 12]` |

**Classify before touching any of them** (the #68 lesson): this family is exactly where the upstream
#857 deadlock and the drain zombie were hiding, and both looked like tightness first. Two members have
since been *solved* and left the family, which gives you their signatures to rule out - the nudge race
is an unwinnable await plus a `SubscriptionState` reset positioned past the data
(`latest-reset-nudge-race-committedoffsetremoved-2026-07-30.md`), and the drain zombie is a poll spin
in `DRAINING` state (`pc-silent-stall-under-contention-2026-07-29.md`).

The `committedOffsetRemoved[3] none` sighting, for whoever picks it up: only the `NONE` parameter runs
that setup block, where a `subscribe`d raw `KafkaConsumer` gets a single `poll(1s)` to complete its join
before `commitSync` - not a guarantee under contention. Seen once, in a deliberately CPU-loaded probe
run during #115, and one sighting is not a rate. The exception names its own remedy, which makes
"just await assignment" tempting; resist that until it is classified, because #100 fixed a *main-code*
bug in exactly this area (a rebalance-time commit killing the broker-poll thread). Reproduce with
`bin/soak-test.sh 'PartitionStateCommittedOffsetIT#committedOffsetRemoved' 20` at a low
`SOAK_FREE_CORES`.

**Explicitly NOT a member: `RebalanceEoSDeadlockTest.noDeadlockOnRevoke`** (1/20). Per the #68 record
its contended failure maps to the real upstream #857 deadlock - that sighting is live confirmation the
deadlock is still on master, with its fix waiting in #29.

## `commitTimeout[2]`, for whoever picks it up (seen 2026-08-06 on astubbs#204)

Failed with incompletes `[8]` where the `multiple=50` parameter pins `[8, 12]`. The test's own javadoc
names **both** outcomes as physically possible - "just the failed offset (for case where processing
finishes during shutdown timeout)" versus "both offsetToError and offsetToGoVerySlow ... when sleep is
longer than the shutdown timeout" - and the parameterisation pins one of them. So the assertion
encodes a *timing* outcome as if it were deterministic, which is the family signature: correct under
quiet conditions, arbitrary under contention. Ambient probe agreed unprompted: *"probe clean - no
rebalance dwell, no lag stagnation, no frozen partitions observed: the fault is likely in the test
itself, not consumer-group progress."*

**Ruled out as a regression from astubbs#204's `ConsumerManager.commitSync` retry-budget change**, on
four independent grounds, recorded because that PR touches commit-timeout behaviour and the name
collision invites exactly the wrong conclusion:

1. **Wrong code path.** This test runs `CommitMode.PERIODIC_TRANSACTIONAL_PRODUCER`, and
   `AbstractParallelEoSStreamProcessor` selects `committer = producerManager` for transactional mode.
   `ConsumerManager.commitSync` has exactly one caller in main - `ConsumerOffsetCommitter:96` - which
   is only reached in the consumer-sync modes. The changed method is never invoked here.
2. **Wrong direction.** That change makes `commitSync` give up *earlier*. Earlier shutdown leaves
   *more* work incomplete, i.e. pushes toward `[8, 12]`. The observed failure is `[8]` - fewer
   incompletes - which is the opposite of what the change could produce even if it were on the path.
3. **Passes locally with the change in place**: `TransactionTimeoutsTest` 3 tests, 0 failures.
4. **Pre-existing membership.** This class is already named as load-sensitive in
   `pc-silent-stall-under-contention-2026-07-29.md` and
   `parallel-integration-tests-flaky-under-concurrency-2026-07-28.md`, and its sibling
   `produceTimeout` is already in the table above.

Do not "fix" this by widening the expected set to accept both outcomes - that would make the test
vacuous, since `[8]` and `[8, 12]` are the only two possibilities. If it is to be deterministic, the
shutdown timeout and the sleep have to be separated far enough that only one outcome is reachable;
otherwise it belongs in the quarantine lane rather than the gating suite.
