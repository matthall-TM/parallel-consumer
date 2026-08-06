# astubbs#177 (confluentinc#833) - "Timeout waiting for commit response"

Branch `test/177-commit-response-timeout`. Verification pass on the triage that called astubbs#177 already
fixed by astubbs#100/astubbs#108 but unreleased.

## Verdict: the triage was right about the trigger, wrong about the class

**Confirmed.** The reported chain reproduces exactly. With the `RebalanceInProgressException` catch
removed from `ConsumerOffsetCommitter.commitDeferringOnRebalance()`, a rejected commit kills the
broker-poll thread; it is the only producer of commit responses, so the control thread - already
blocked in `commitAndWait()` - waits out `offsetCommitTimeout` and dies with the reported message.
So astubbs#100/astubbs#108 do fix the reported trigger, and 0.6.0.0 is still unreleased (astubbs#186).

**But the misleading symptom was never fixed, only two of its causes were.** Any *other* exception on
the poll thread still produced the same uninformative message: broker down, offset encoding,
authorization. Fixing exceptions one at a time cannot close that, and the message named neither the
failing subsystem nor the failure.

## Still open

- **A dead poll thread is reported, but not promptly.** The control thread still waits out the whole
  `offsetCommitTimeout` before anything notices. Only then does it supervise and report the real
  cause. Releasing waiters *at* the moment the poller dies needs a liveness signal pushed into
  `ConsumerOffsetCommitter` - the `ConsumerManager.setCloseInProgressSignal` pattern is the precedent.
  Not done here: it is new cross-thread state, and the diagnosis is already correct without it.
- **FALSIFIED, do not retry:** moving/adding `brokerPollSubsystem.supervise()` *earlier* in
  `controlLoop()` does not help. Measured. The poller dies while servicing the commit the control
  thread is already blocked on, so the control thread never reaches the top of the loop. The supervise
  call has to be on the commit *failure* path, which is where it now is.

## Notes for whoever touches `ConsumerManager.commitSync`

Its retry budget is now cumulative per commit call (`startedTime` outside the loop, matching
`poll()`). It used to reset every attempt, so it retried forever whenever an attempt failed faster
than the budget. If you reintroduce a per-attempt capture, `ConsumerManagerCommitRetryBudgetTest`
fails - that is the point of it.
