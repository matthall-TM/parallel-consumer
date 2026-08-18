# The add-side epoch check can compare a stale state against itself, and is TOCTOU against its own loop

The defect behind confluentinc#909, stated as the mechanism rather than the symptom. Recorded because
astubbs/parallel-consumer#31 fixes the **consequence** at the shard and deliberately does **not**
repair this.

**Not a granularity problem.** An earlier version of this note framed it as "per-batch on add vs
per-container on take". That is wrong and was corrected: `EpochAndRecordsMap.RecordsAndEpoch` carries
a single `epochOfPartitionAtPoll` for its whole `List<ConsumerRecord>`, so every record in a batch
has the same epoch and a per-record check would return the identical answer. Per-batch is the correct
granularity for the data. The take side is per-container because a shard accumulates containers of
*different* epochs. Both are right.

## The two real faults

1. **It can compare a stale state against itself.** `epochIsStale` reads
   `getPartitionsAssignmentEpoch()` from the `PartitionState` the caller already holds, and that field
   is a `final long` captured at construction. A control thread holding the pre-rebalance state
   compares that state's old epoch against the batch's old epoch, finds them equal, and passes. Every
   other staleness check in the codebase consults **live** state via
   `PartitionStateManager.getPartitionState` - only this one does not.
2. **It is TOCTOU against its own loop.** `maybeRegisterNewPollBatchAsWork` evaluates the guard once
   and then loops inserting into the **live** `ShardManager`
   (`getShardManager()` resolves `module.workManager().getSm()`). A rebalance landing mid-loop puts
   old-epoch containers into live shards even when the check was legitimately correct when it ran.

Fault 1 is the one to fix - it is a real comparison error, not a race. Re-checking per record would
not touch it (same stale state, same answer) and would only narrow fault 2, never close it.

## Why this is load-bearing rather than belt-and-braces

`9a966860b` (*refactor: Queue unification*, confluentinc#219, 2022-04-22) **removed four
`synchronized (partitionStates)` blocks**, justified in its own commit body:

> Synchronisation of PartitionState map no longer needed due to stronger epoch tracking
> … which enables a proactive epoch check before registering the work.

So this check was intended to be strong enough to **replace the lock**. Comparing a stale state
against itself, it is not, and nothing since has re-established what the lock gave. The earlier design
note (`3d48334fb`, 2020-12-14, *"Check for stale epochs on starting work"*) describes the *take*-side
check, which remains sound.

## What astubbs#31 does and does not do

Fixes the consequence: `ProcessingShard.addWorkContainer` replaces a stale RESIDENT rather than
dropping the fresh arrival, so no record is lost. Leaves both faults above in place.

A candidate repair - reject a stale ARRIVAL at the insert, consulting live state - is filed in
`docs/refactoring.md` under `state/ProcessingShard.java`, with the two measured reasons it is not a
one-liner: it NPEs three `PartitionStateCommittedOffsetTest` tests because
`PartitionStateManager.getPartitionState` is unguarded, and it makes the stale-resident branch
unreachable from every public entry point. Note it addresses fault 1 only incidentally, by consulting
live state at a later point; fixing `epochIsStale` to consult `pm` directly is the narrower change and
has not been assessed.

Reachability proof and the discarded explanations:
[`docs/solutions/logic-errors/909-registration-race-reachability-proof-2026-08-18.md`](../solutions/logic-errors/909-registration-race-reachability-proof-2026-08-18.md).
