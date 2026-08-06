# Generated Truth assertions: what documenting astubbs#180 did NOT fix

[astubbs#180](https://github.com/astubbs/parallel-consumer/issues/180) /
[confluentinc#861](https://github.com/confluentinc/parallel-consumer/issues/861) -
*"io.confluent.parallelconsumer.ManagedTruth.assertThat cannot be found"* - is
answered by documentation plus two small guard-rail changes. The **underlying build shape is
unchanged**, so the trap can still be sprung; it is now just signposted. Recorded here so a future
session does not re-triage it from scratch, and knows which fixes were considered and why they were
not taken.

## What landed

- `AGENTS.md` → *Building and running the tests*: the fresh-clone recipe, the literal error strings,
  and a table of which invocations work and which fail.
- `pom.xml`: a `<message>` on the enforcer's `reactorModuleConvergence` rule. The default text
  ("Module parents have been found which could not be found in the reactor") is what `-pl <module>`
  prints and it names no fix; the message now points at `-am` and at the generated assertions.
- `bin/build.sh`: its usage example was literally `bin/build.sh -pl parallel-consumer-core` - the
  broken invocation. Now `-am`.

## Verified behaviour (fork, 2026-08-05, JDK 17)

| Command | Outcome |
|---|---|
| `./mvnw clean install -DskipTests` | BUILD SUCCESS, 155 generated `.java` under `parallel-consumer-core/target/generated-test-sources` |
| `./mvnw test-compile` (root) | BUILD SUCCESS, 11/11 modules |
| `./mvnw -pl parallel-consumer-core -am test-compile` | BUILD SUCCESS |
| `./mvnw -pl parallel-consumer-core test-compile` | BUILD FAILURE, enforcer `ReactorModuleConvergence` at `validate` |
| `./mvnw compile` (root), empty local repo | **BUILD FAILURE** at `parallel-consumer-vertx` [3/11]: *"Could not find artifact bz.stub.parallelconsumer:parallel-consumer-core:jar:tests:0.6.0.0-SNAPSHOT in central"*. `compile` stops before `test-compile`, so core's test-jar is never built for the reactor to share |
| `./mvnw compile` (root), test-jar already installed | BUILD SUCCESS **and generates nothing** - the truth-generator goal does not appear in core's goal list at all |
| `./mvnw -pl parallel-consumer-core compiler:testCompile` (IDE-shaped: no lifecycle phases) | `cannot find symbol: class ManagedTruth` + `package io.confluent.parallelconsumer.integrationTests does not exist` |

The two `compile` rows are the whole reason to re-read this table carefully. The first pass recorded
only the second one, because it was run against a developer `~/.m2` that already held
`parallel-consumer-core-0.6.0.0-SNAPSHOT-tests.jar` from an earlier `install` - so the "silent
success" was an artefact of the machine, not the behaviour a newcomer gets. **To verify anything
about a fresh clone, isolate the local repository**, e.g. hard-link a copy and delete the project's
own snapshots from it (`cp -Rl ~/.m2/repository <tmp>` then
`rm -rf <tmp>/bz/stub/parallelconsumer`, and build with `-Dmaven.repo.local=<tmp>`). That keeps the
shared `~/.m2` intact and does not re-download third-party dependencies. Two other traps found the
same way: `-o` (offline) changes the error text, and a stale `target/test-classes` from an earlier
run can mask the IDE-shaped failure entirely.

## Still open

- **The IDE path has no guard.** The enforcer message only fires for `-pl` without `-am`. An IDE that
  compiles test sources itself never runs Maven's `validate`, so the *most likely* way a newcomer
  meets this bug is the one path that still produces only a raw `cannot find symbol`. Considered and
  rejected for now: a `maven-enforcer` `requireFilesExist` on the generated dir (fires at `validate`,
  which the IDE also skips - so it would add a failure mode for CLI users while doing nothing for the
  people who need it), and checking the generated sources into git (defeats the generator, and
  they drift silently against the classes they assert on). A real fix is probably an IDE run
  configuration or an `.idea/` pre-build step, which is per-IDE and unverifiable in CI. Not worth it
  until someone reports the docs did not land.

- **`cleanTargetDir=false` does not self-repair a partial `target/`.** Reproducible: from a good
  build, `rm -rf parallel-consumer-core/target/generated-test-sources` then
  `./mvnw install -DskipTests` regenerates only **135 of 155** files and fails with ~190
  `cannot find symbol` errors *inside the generated code* - `ManagedTruth.java` referencing
  `ParallelConsumerOptionsSubject`, `CommitModeSubject` and friends that were not regenerated.
  `./mvnw clean install -DskipTests` is fine. Documented as "don't hand-delete parts of `target/`"
  rather than fixed, because flipping `cleanTargetDir` to `true` would wipe the
  `truth-assertions-templates` output on every build, and the templates are the half a human is meant
  to be able to extend. Wants a check of whether `truth-generator-maven-plugin` can clean only the
  `managed` tree before anyone flips the flag.

- **The test-jar coupling itself** ([astubbs#132](https://github.com/astubbs/parallel-consumer/issues/132),
  [confluentinc#162](https://github.com/confluentinc/parallel-consumer/issues/162)) is untouched. That
  mirror's title - *"mvn compile fails if test-jar of parallel-consumer-core was not previously
  installed"* - is the fresh-clone `compile` failure in the table above, filed from the other end.
  The vertx/reactor/mutiny/example
  modules depend on `bz.stub.parallelconsumer:parallel-consumer-core:jar:tests`, which exists only
  after core is packaged and installed. The *release* pipeline's instance is handled
  (`preparationGoals: clean install`); the contributor path is handled only by "run install first".
  Removing the coupling means extracting the shared test fixtures into their own module - a real
  refactor, and a candidate for `docs/refactoring.md` if it is ever wanted, not a doc fix.
