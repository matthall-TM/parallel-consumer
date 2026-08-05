# Release 0.6.0.0

Not yet released: the pom is `0.6.0.0-SNAPSHOT`, there is no `v0.6.0.0` tag, and the changelog section
is written. Cutting it = dispatch the **Release** workflow with `releaseVersion=0.6.0.0` and the next
dev version; `release:prepare` rewrites the poms, tags `v0.6.0.0` and pushes to `master`, then that tag
is deployed to Maven Central and a GitHub release is cut (AGENTS.md → *Releasing*). `publish.yml`
publishes snapshots only - it does not tag or release.

**No longer blocked by the quarantine guard** - #80 emptied the registry when it merged, so
`release.yml`'s "no release while tests are quarantined" gate now passes.

**Before dispatching, drop the `(unreleased)` suffix from the `== 0.6.0.0 (unreleased)` changelog
heading.** The release body is that section rendered by `bin/release-notes.py`; it matches a suffixed
heading deliberately (so a rehearsal is not blocked by it) but warns, because the frozen section should
name the version alone. Rehearse with `bin/release-notes.py 0.6.0.0` - that prints the exact body the
release page will show, and a **Dry run** of the workflow puts it in the job summary.
