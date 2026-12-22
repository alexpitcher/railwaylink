# Reporting a problem

Every RailwayLink jar records the exact source it was built from, so a crash report or log can be traced to one commit without guessing from the file name.

## Find the build line

- **Log:** at startup the mod logs one line, for example
  `RailwayLink 0.1.1 commit 8b1fa9907f6e8bced1f6e4a3cf11a10d5fe3f63e, CI run 194`.
  Search `latest.log` for `RailwayLink ` followed by the version and `commit`.
- **Crash report:** under *System Details* there is a `RailwayLink build` entry with the same text.
- **Jar:** `META-INF/MANIFEST.MF` has `RailwayLink-Commit`, `RailwayLink-Dirty` and `RailwayLink-Run`; the same values are in `railwaylink-build.properties` at the root of the jar.

The semantic version only changes on a release; the commit changes with every build.

## Read it

- `git show <commit>` on this repository shows the exact source of that jar.
- `CI run <n>` is the GitHub Actions run number that built it, or `local` for a build made on someone's machine.
- *(built from a working tree with uncommitted changes)* means the jar was built locally with edits that are not in that commit, so the commit alone does not reproduce it. A jar from CI is never marked this way.
- `unknown` means the jar carries no build information (a development run from an IDE, or a jar from before this was added).

## What to include

The build line, the full `latest.log` or crash report, Minecraft/Forge/MTR versions and whether BorderLink is installed.
