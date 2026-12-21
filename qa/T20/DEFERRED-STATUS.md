# T20 — P1 release engineering: status (2026-12-21)

## Delivered & verified

| Deliverable | Path | Verification |
|---|---|---|
| Bilingual README incl. command reference, fidelity grading table, config, build, non-goals, **Verification status** | `README.md` | `qa/T20/doc-audit.txt`: 0 FAIL |
| Release checklist (user-only steps marked) | `RELEASE_CHECKLIST.md` | ticked items have repo evidence |
| Tag-triggered release workflow (1.20.1 Forge jar asset) | `.github/workflows/release.yml` | YAML in repo; local same-command build green (`qa/T20/ci-release.log`) |
| Modrinth listing copy (EN + zh_cn) | `docs/publish/modrinth.md` | fidelity text cross-checked against `docs/fidelity.md` |
| CurseForge listing copy (EN + zh_cn) | `docs/publish/curseforge.md` | same |
| Changelog | `CHANGELOG.md` | updated with T17/T18 verification status |
| Version `1.0.0+1.20.1-forge` | `gradle.properties` | jar name `chunkporter-1.0.0+1.20.1-forge.jar` produced |
| Doc-audit script + failure capture | `qa/T20/audit.sh`, `doc-audit.txt`, `doc-audit-failure.txt` | injected misspelling caught (`FAIL subcommand 'preflight'`) |
| Jar content check | `qa/T20/jar-check.txt` | mods.toml, lang, mixins, refmap, 159 core classes, no harness |
| CI dry-run log | `qa/T20/ci-release.log` | local build/tests green |

## Still user steps (not blockers for the deliverables above)

1. Push the tag `v1.0.0+1.20.1-forge` (or create the GitHub release) so
   `.github/workflows/release.yml` actually runs and attaches the jar. No remote push was
   made (no push permission requested).
2. Upload the jar to Modrinth / CurseForge with the copy in `docs/publish/` (account
   credentials are held by the user).

## Dependency note

T18 (FarmingTales 367-mod live test) is complete: `qa/T18/farmtales-report.md`
(export 277 chunks → import → re-export 280 chunks, zero crashes; residual nbtdiff
differences attributed to live-world ticking; limitation: no maid/drawers block entities
in that save). README/CHANGELOG now state exactly that, without overclaiming.
