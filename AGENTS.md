# qbit-backups

Level: Installed by others

## Before editing

Read [README.md](README.md), [CONTRIBUTING.md](CONTRIBUTING.md), [CODE_STYLE.md](CODE_STYLE.md) for setup and conventions on this branch.
Apply the existing project instructions in [AGENT-NOTES.md](AGENT-NOTES.md) and [CLAUDE-NOTES.md](CLAUDE-NOTES.md).
Edit the notes when project rules change. Keep `CLAUDE.md` as the single `@AGENTS.md` import.
For vulnerability reports, follow [SECURITY.md](SECURITY.md).

## Where to work

Start in `src/`. Check dependencies and build plugins in `pom.xml`.
Use `checkstyle/` for style rules.
Review `docs/` when changing public behavior or configuration.
Use disposable data for backup and restore checks. Never target a live database for a test restore.

## Checks

Run `./mvnw verify` from the Maven project root.
Update `CHANGELOG.md` for user-visible changes.
Run `git diff --check` and report failed or skipped checks, including any missing prerequisites.

## Differences

Check `.gitea/workflows/` and `.github/workflows/` separately before changing automation.
