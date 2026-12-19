# Chunk Porter i18n keys

All user-facing chat, toast and GUI strings resolve through
`assets/chunkporter/lang/en_us.json` and `zh_cn.json`. The two files must
contain the **exact same key set** — `LangParityTest` (forge module) enforces
this and fails the build on drift.

Conventions:

- Namespace `gui.chunkporter.*` for GUI screens and toasts (pause-menu return).
- Namespace `commands.chunkporter.*` for command feedback.
- The `[Chunk Porter]` / `Chunk Porter:` line prefixes and the command syntax
  (`/chunkporter ...`) stay inside the translations, one chat line per key.
- Numeric placeholders use positional form (`%1$s`) whenever a translation
  needs a different argument order from English.
- Server-side warnings from core (`ExportResult.warnings()`, parser details
  such as flag-arity text, `RangeSpec` errors) arrive as English `%s` details —
  the frame around them is translated, the core stays loader-free (per plan:
  "without touching the parser").
- Log lines (not user-facing) stay English; executor feedback lines echo the
  localized chat text into `logs/latest.log`.

## GUI keys

| Key | en_us | zh_cn |
|---|---|---|
| `gui.chunkporter.title` | Chunk Porter | 区块搬运工 |
| `gui.chunkporter.return_to_source` | Return to Server or World | 返回服务器或存档 |
| `gui.chunkporter.return_unavailable` | Cannot return to %1$s: %2$s | 无法返回 %1$s：%2$s |
| `gui.chunkporter.return_missing_save` | the source world no longer exists | 源存档已不存在 |
| `gui.chunkporter.return_bad_address` | the source server address is invalid | 源服务器地址无效 |
| `gui.chunkporter.return_busy` | The imported world is still shutting down; try again. | 导入的世界仍在关闭中，请重试。 |
| `gui.chunkporter.return_failed` | Return to %s failed, reopening the imported world | 返回 %s 失败，正在重新打开导入的世界 |

## Usage block (printed after parse errors and export usage errors)

| Key | en_us | zh_cn |
|---|---|---|
| `commands.chunkporter.usage.header` | Usage: /chunkporter <subcommand> [args] [flags] (client-local; never sent to the server) | 用法：/chunkporter <子命令> [参数] [选项]（仅本地执行，不会发送到服务器） |
| `commands.chunkporter.usage.export` | export --radius \<r\> \| --rect \<x1\> \<z1\> \<x2\> \<z2\> [--name \<name\>] [--strict] | export --radius \<半径\> \| --rect \<x1\> \<z1\> \<x2\> \<z2\> [--name \<名称\>] [--strict] |
| `commands.chunkporter.usage.cache` | cache info \| cache clear | 同左 |
| `commands.chunkporter.usage.info` | info \<file\> | info \<文件\> |
| `commands.chunkporter.usage.import` | import \<file\> [--into-current] [--at \<x\> \<z\> \| --to-origin] [--name \<name\>] | import \<文件\> [--into-current] [--at \<x\> \<z\> \| --to-origin] [--name \<名称\>] |
| `commands.chunkporter.usage.preflight` | preflight --radius \<r\> \| --rect \<x1\> \<z1\> \<x2\> \<z2\> [--strict] | 同 export 行（半径/名称译出） |
| `commands.chunkporter.usage.note` | Note: no tab completion in v1; see docs/commands.md. | 注意：v1 暂不支持 Tab 补全；详见 docs/commands.md。 |

## Parser errors (core key `error.*` → lang key `commands.chunkporter.error.*`)

`ChatFeedback.printError` maps the core parser's stable keys; `%s` carries the
parser's detail token.

| Core key | Lang key | Detail |
|---|---|---|
| `error.empty` | `commands.chunkporter.error.empty` | — |
| `error.not_chunkporter` | `commands.chunkporter.error.not_chunkporter` | the token |
| `error.missing_subcommand` | `commands.chunkporter.error.missing_subcommand` | — |
| `error.unknown_subcommand` | `commands.chunkporter.error.unknown_subcommand` | the token |
| `error.unknown_flag` | `commands.chunkporter.error.unknown_flag` | the flag |
| `error.flag_conflict` | `commands.chunkporter.error.flag_conflict` | full parser text (English) |
| `error.flag_arity` | `commands.chunkporter.error.flag_arity` | full parser text (English) |
| `error.not_integer` | `commands.chunkporter.error.not_integer` | full parser text (English) |

## Command feedback keys

### export

| Key | Args |
|---|---|
| `commands.chunkporter.export.join_first` | — |
| `commands.chunkporter.export.join_first_server_export` | — |
| `commands.chunkporter.export.error_positional` | — |
| `commands.chunkporter.export.error_range_flag` | — |
| `commands.chunkporter.export.invalid_range` | %s = RangeSpec error text |
| `commands.chunkporter.export.failed` | %s = exception message |
| `commands.chunkporter.export.unsynced` | %s = decision/type/position |
| `commands.chunkporter.export.more_unsynced` | %s = remaining count |
| `commands.chunkporter.export.preflight_summary` | %s = unsynced count |
| `commands.chunkporter.export.refused_strict` | %s = unsynced count |
| `commands.chunkporter.export.nothing_recorded` | — |
| `commands.chunkporter.export.summary` | %1$s chunks, %2$s path, %3$s size |
| `commands.chunkporter.export.summary_missing` | %1$s chunks, %2$s missing, %3$s path, %4$s size |
| `commands.chunkporter.export.missing_data` | %2$s = chunk list (max 20) || `commands.chunkporter.export.historical` | — |
| `commands.chunkporter.warning_line` | %s = core warning text |

### cache

| Key | Args |
|---|---|
| `commands.chunkporter.cache.usage` | — |
| `commands.chunkporter.cache.disabled` | — |
| `commands.chunkporter.cache.empty` | — |
| `commands.chunkporter.cache.info` | %1$s buckets, %2$s chunks, %3$s size |
| `commands.chunkporter.cache.bucket` | %1$s source, %2$s dim, %3$s chunks, %4$s size |
| `commands.chunkporter.cache.more_buckets` | %s = remaining count |
| `commands.chunkporter.cache.cleared` | %1$s buckets, %2$s chunks, %3$s size |

### info

| Key | Args |
|---|---|
| `commands.chunkporter.info.need_file` | — |
| `commands.chunkporter.info.one_file` | %s = argument count |
| `commands.chunkporter.info.invalid_file` | %s = reason (blank name / invalid path) |
| `commands.chunkporter.info.file_not_found` | %s = resolved path |
| `commands.chunkporter.info.not_valid` | %1$s path, %2$s format error |
| `commands.chunkporter.info.read_failed` | %1$s path, %2$s IO error |
| `commands.chunkporter.info.header` | %s = path |
| `commands.chunkporter.info.field` | %1$s = summary label, %2$s = value |
| `commands.chunkporter.info.fingerprint_mismatch` | %1$s file hash, %2$s instance hash |
| `commands.chunkporter.info.fingerprint_skipped` | — |

Note: the summary labels themselves (`FormatVersion`, `SourceMC`, `Dim`,
`Range`, `Chunks`, `CoordMode`, `ModFingerprint` …) come from core
`CportSummary.lines()` and are deliberately **not** translated — their exact
formatting is a tested contract (fingerprint/range summary formatting must not
change).

### import

| Key | Args |
|---|---|
| `commands.chunkporter.import.need_file` | — |
| `commands.chunkporter.import.one_file` | %s = argument count |
| `commands.chunkporter.import.need_session` | — |
| `commands.chunkporter.import.invalid_file` | %s = reason |
| `commands.chunkporter.import.file_not_found` | %s = resolved path |
| `commands.chunkporter.import.already_running` | — |
| `commands.chunkporter.import.bad_name` | %s = WorldNaming rejection text |
| `commands.chunkporter.import.creating` | %1$s generator label, %2$s file name |
| `commands.chunkporter.import.failed` | %s = exception message |
| `commands.chunkporter.import.into_current_hosted` | — |
| `commands.chunkporter.import.into_current_need_world` | — |
| `commands.chunkporter.import.name_ignored` | — |
| `commands.chunkporter.import.saving_closing` | — |
| `commands.chunkporter.import.into_current_done` | %1$s chunks, %2$s level, %3$s dim, %4$s/%5$s shift |
| `commands.chunkporter.import.backup` | %s = backup dir |
| `commands.chunkporter.import.reopening` | %s = level id |
| `commands.chunkporter.import.into_current_failed` | %s = exception message |

### preflight

| Key | Args |
|---|---|
| `commands.chunkporter.preflight.unavailable` | — |

### server (`/chunkporter export` on the server)

| Key | Args |
|---|---|
| `commands.chunkporter.server.usage` | — |
| `commands.chunkporter.server.radius_needs_player` | — |
| `commands.chunkporter.server.exported` | %1$s chunks, %2$s entities, %3$s dim, %4$s file, %5$s ms |
| `commands.chunkporter.server.cap_exceeded` | %1$s range, %2$s count, %3$s limit, %4$s config key (`maxExportChunks`) |
| `commands.chunkporter.server.export_failed` | %1$s range, %2$s error |

### transfer (server export streaming back to the client)

| Key | Args |
|---|---|
| `commands.chunkporter.transfer.received` | %1$s file, %2$s size |
| `commands.chunkporter.transfer.import_hint` | %s = file name |
| `commands.chunkporter.transfer.aborted` | %s = reason |
| `commands.chunkporter.transfer.failed` | %s = error |
| `commands.chunkporter.transfer.failed_context` | %1$s context, %2$s error |

## Config keys

### `config/chunkporter-client.toml` (`ClientConfig`)

| Key | Default | Meaning |
|---|---|---|
| `worldGenerator` | `minecraft:flat` | overworld preset for `/chunkporter import` (`flat` / `the_void` / `normal`, with or without the `minecraft:` prefix) |
| `cacheDirectory` | `chunkporter/cache` | recording cache root; relative paths resolve against the game directory (`<gameDir>/chunkporter/cache`); `-Dchunkporter.cache.dir` overrides it |
| `lowDiskThresholdMiB` | `1024` | usable-space threshold (MiB) for the low-disk warning; `0` disables it |
| `preflightStrictDefault` | `false` | strict default for export/preflight when `--strict` is absent |

### `config/chunkporter-server.toml` (`ServerExportConfig`)

| Key | Default | Meaning |
|---|---|---|
| `maxExportChunks` | `4096` (= 64x64) | chunk-column ceiling per export command |
| `streamWindowFrames` | `8` | unacknowledged data frames while streaming an export |
| `frameSizeKiB` | `32` | raw payload per streamed data frame; clamped to the transfer format ceiling (32 KiB) |

Invalid values fall back to the documented default and log one warning:
`ForgeConfigSpec` corrects out-of-range TOML values at load (logged by the
config system), and the `sanitize*` policy methods in `ClientConfig` /
`ServerExportConfig` add a per-value fallback + warning line (proven by
`ConfigValidationTest`, evidence `qa/T19/invalid-config.txt`).

## Tests guarding the contract

- `forge-1.20.1/.../i18n/LangParityTest` — identical key sets in both lang
  files; writes `qa/T19/lang-parity.txt`.
- `forge-1.20.1/.../config/ConfigValidationTest` — invalid config values fall
  back to defaults with a warning flag; writes `qa/T19/invalid-config.txt`.
- `core/.../cport/CportSummaryTest`, `ModFingerprintTest` — summary /
  fingerprint formatting unchanged.
