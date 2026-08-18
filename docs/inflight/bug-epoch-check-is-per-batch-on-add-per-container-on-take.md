# The add-side epoch check is per-BATCH; every other check is per-CONTAINER and live

The defect behind confluentinc#909, stated as the asymmetry rather than the symptom. Recorded because
astubbs/parallel-consumer#31 fixes the **consequence** at the shard and deliberately does **not**
repair this.

| Path | Check | Granularity | State it consults |
|---|---|---|---|
| Add | `PartitionState.epochIsStale(recordsAndEpoch)` | **once per batch** | the `PartitionState` the caller already holds, whose `partitionsAssignmentEpoch` is a `final long` captured at construction |
| Take | `PartitionStateManager.couldBeTakenAsWork` → `checkIfWorkIsStale` | per container | **live**, via `pm.getPartitionState` |
| Complete | `WorkManager.handleFutureResult` → `checkIfWorkIsStale` | per container | **live** |

`maybeRegisterNewPollBatchAsWork` evaluates the guard once and then **loops** inserting containers, so
a rebalance landing mid-loop puts old-epoch containers into live shards. If the held `PartitionState`
has itself gone stale, the guard compares its own old epoch against the batch's old epoch, they match,
and the whole batch is waved through.

## Why this matters more than it looks

The add-side check is not a belt-and-braces extra. `9a966860b` (*refactor: Queue unification*, confluentinc#219,
2022-04-22) **removed four `synchronized (partitionStates)` blocks** and justified it in the commit
body:

> Synchronisation of PartitionState map no longer needed due to stronger epoch tracking
> … which enables a proactive epoch check before registering the work.

So this check was intended to be **strong enough to replace the lock**. Being per-batch and evaluated
against a possibly-stale state, it is not - and nothing since has re-established what the lock gave.
The earlier design note (`3d48334fb`, 2020-12-14, *"Check for stale epochs on starting work"*) is the
*take*-side check, which remains sound.

## What astubbs#31 does and does not do

Fixes the consequence: `ProcessingShard.addWorkContainer` replaces a stale RESIDENT rather than
dropping the fresh arrival, so no record is lost. Does **not** make the add-side check per-container
or live.

The obvious repair - reject a stale ARRIVAL at the insert - is filed in `docs/refactoring.md` under
`state/ProcessingShard.java`, with the two measured reasons it is not a one-liner: it NPEs three
`PartitionStateCommittedOffsetTest` tests because `PartitionStateManager.getPartitionState` is
unguarded, and it makes the stale-resident branch unreachable from every public entry point.

Reachability proof and the discarded explanations:
[`docs/solutions/logic-errors/909-registration-race-reachability-proof-2026-08-18.md`](../solutions/logic-errors/909-registration-race-reachability-proof-2026-08-18.md).
