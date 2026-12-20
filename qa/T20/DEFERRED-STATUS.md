# T20 — P1 release engineering: status

Prepared on 2026-12-20 in the main worktree (master), while the T22/T23/T24/T17
lanes run in parallel worktrees.

## Delivered in this pass

| Deliverable | Path | Verified |
|---|---|---|
| Bilingual README with command reference, fidelity grading table, config, build, explicit non-goals | `README.md` | `qa/T20/doc-audit.txt`: 0 FAIL (subcommands/flags/server literals vs code, links, honesty checks) |
| Release checklist (including user-only upload steps) | `RELEASE_CHECKLIST.md` | checklist exists; T18 gate explicit |
| Tag-triggered release workflow (single release asset = 1.20.1 Forge jar) | `.github/workflows/release.yml` | YAML written; not executed (requires a pushed tag — user step) |
| Modrinth listing copy (EN + zh_cn) | `docs/publish/modrinth.md` | fidelity text cross-checked against `docs/fidelity.md` |
| CurseForge listing copy (EN + zh_cn) | `docs/publish/curseforge.md` | same |
| Changelog | `CHANGELOG.md` | — |
| Version number `1.0.0+1.20.1-forge` | `gradle.properties` (`mod_version`) | build verified in this pass |
| Doc-audit failure sensitivity | `qa/T20/doc-audit-failure.txt` | injected `/chunkporter preflight` → `/chunkporter preflite` mismatch was caught (`FAIL subcommand 'preflight'`), README restored afterwards |

## Not yet satisfied — why T20 is NOT checked off

1. **Depends on T18** (FarmingTales 367-mod high-pressure QA). T18 is still open
   (no live game launcher in this session's tool set; it needs the real
   FarmingTales instance). The checklist and README deliberately do not claim
   T18 passed.
2. **CI release on a tag is not executed**: pushing a tag / creating a GitHub
   release is a user-authorized step; no remote push was made. `release.yml` is
   written and follows the existing `build.yml` pattern (JDK 17, wrapper).
3. **Modrinth / CurseForge uploads** are user steps by plan definition (account
   credentials are not held by the agent).

## How to finish T20 after T18

1. Run the checklist `## 3 冒烟` + `## 4 自动回归与高压实测` and attach the T18 report.
2. Review the release workflow once on a real tag (`v1.0.0+1.20.1-forge`).
3. Upload the jar with `docs/publish/*.md` copy, then tick the user steps.
