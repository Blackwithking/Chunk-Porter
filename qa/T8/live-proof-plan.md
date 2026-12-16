# Live entity proof — exact sequence for the T17 harness

Status: **not executed**. This file is the script for T17 (automation harness + the
T13 importer), because a live client is a single shared resource and no importer
exists yet. Every step below is written as the exact action, so T17 runs it without
re-deciding anything.

Everything is captured under `qa/T17/entities/`:

```
qa/T17/entities/setup.log                 MCP launch / join / op transcript
qa/T17/entities/placement-chat.log        the chat lines of every command below
qa/T17/entities/export-summary.txt        the exporter's own chat summary
qa/T17/entities/cport-nbt-dump.txt        Entities blocks read back from the file
qa/T17/entities/assertions.txt            Stage A PASS/FAIL lines
qa/T17/entities/roundtrip-nbt-dump.txt    Entities blocks read back after import
qa/T17/entities/roundtrip-assertions.txt  Stage B PASS/FAIL lines
qa/T17/entities/stand.png                 armour stand with helmet, imported
qa/T17/entities/pig.png                   pig wearing the name "Bacon"
qa/T17/entities/sheep-leash.png           sheep tied to the fence post
qa/T17/entities/player-absent.png         /execute if entity @a[name=!<mover>] -> 0
qa/T17/entities/maid.log                  modded-entity skew (no crash) — see step 9
```

## 0. Preconditions

- Forge 1.20.1 client + dedicated server from this repo (`./gradlew build`),
  `forge-1.20.1/build/libs/chunkporter-<mod_version>.jar` copied into both `mods/`
  directories.
- Server: `online_mode=false` so the MCP client can join, flat world, cheats on,
  game mode creative, time noon (`/time set noon`) for usable screenshots.
- Client launched through MCP with `-Dmcp.remote_control=true` (the bridge needs it).
- The player is the **mover**: it must stand inside the export range, because the
  strictest player-exclusion case is the exporter's own player.

## 1. Launch

```
minecraft-mod-mcp_launch_server { version: "1.20.1", loader: "forge", server_type: "forge",
                                  level_type: "flat", online_mode: false, difficulty: "peaceful",
                                  gamemode: "creative", port: 25565, max_players: 4 }
minecraft-mod-mcp_launch_minecraft { version: "1.20.1", loader: "forge",
                                     server: "localhost", server_port: 25565,
                                     jvm_args: "-Dmcp.remote_control=true", memory: 3072 }
```

Wait for the world, then:

```
minecraft-mod-mcp_get_player_info            -> record name + UUID + position (the "mover")
minecraft-mod-mcp_execute_command  "/op <mover>"
minecraft-mod-mcp_execute_command  "/gamemode creative"
minecraft-mod-mcp_execute_command  "/time set noon"
minecraft-mod-mcp_execute_command  "/tp <mover> 0 4 0 0 20"     # fixed spot, fixed look
```

Record the mover's UUID from `get_player_info`; it is needed by assertion A3.

## 2. Place the three vanilla cases + the leash knot

All at ~ = (0, 4, 0). Coordinates are relative to the mover; the last command
prints the absolute spot.

```
/summon minecraft:armor_stand ~2 ~ ~ {NoGravity:1b,ShowArms:1b,Invulnerable:1b,
    CustomName:'"QA stand"',
    ArmorItems:[{},{},{},{id:"minecraft:diamond_helmet",Count:1b}],
    HandItems:[{id:"minecraft:iron_sword",Count:1b},{}]}
```

```
/summon minecraft:pig ~ ~ ~2 {CustomName:'"Bacon"',CustomNameVisible:1b,
    Saddle:1b,NoAI:1b,Health:8.0f,PersistenceRequired:1b}
```

```
/setblock ~-2 ~ ~4 minecraft:oak_fence
/summon minecraft:sheep ~-2 ~ ~3 {CustomName:'"Wooly"',CustomNameVisible:1b,
    Leash:{X:<fenceX>,Y:<fenceY>,Z:<fenceZ>},NoAI:1b}
```

`<fenceX/Y/Z>` are the absolute block coordinates of the block placed by
`/setblock` (read them from `/execute if block` or from `get_player_info` +
the `~-2 ~ ~4` offsets). Summoning a mob with a `Leash` compound that carries
`X`/`Y`/`Z` makes vanilla recreate the leash knot at that block
(`LeashFenceKnotEntity.getOrCreateKnot`), which is exactly the object the client
must see to export a leash.

Expected tracked entities inside a radius-3 range: **4** — stand, pig, sheep,
leash knot. The mover is the 5th tracked entity and must never appear.

## 3. Export

```
minecraft-mod-mcp_execute_command  "/chunkporter export ..."
```

Use the exact sub-command spelling shipped by T9 for the current position and a
radius of 3 chunks; paste the literal chat line into
`placement-chat.log` and the exporter's summary into `export-summary.txt`.
The file lands in `.minecraft/chunkporter/exports/` with a Windows-safe dimension
name (`cport-minecraft_overworld-<yyyyMMdd-HHmmss>.cport`, per T10). Copy it to
`qa/T17/entities/` and record its path and size in `export-summary.txt`.

## 4. Stage A — assert on the exported file (no importer needed)

Read the file with `com.chunkporter.core.cport.CportReader`, walk
`Chunks[].Data.Entities`, and append one PASS/FAIL line per check to
`assertions.txt`; dump every entity compound (pretty-printed) to
`cport-nbt-dump.txt`.

- **A1 entity count** — `Entities` contains exactly 4 compounds across the
  exported chunks (stand, pig, sheep, knot). Any extra entity is reported by name.
- **A2 no player id** — no top-level compound and no nested `Passengers`
  compound anywhere has `id == "minecraft:player"`.
- **A3 no mover UUID** — a deep search of every tag in every compound finds no
  `UUID`/`UUIDMost`/`UUIDLeast`/int-array equal to the mover's UUID recorded in
  step 1, and no `Leash`/`Owner`/`RootVehicle`/`Attach` referencing it.
- **A4 stand fidelity** — the armoured stand has `ShowArms: 1b`,
  `ArmorItems[3].id == "minecraft:diamond_helmet"`,
  `HandItems[0].id == "minecraft:iron_sword"`, and `CustomName` containing
  `QA stand`.
- **A5 pig fidelity** — the pig has `CustomName` containing `Bacon`,
  `CustomNameVisible: 1b`, `Saddle: 1b`, `Health: 8.0f`, and `id` exactly
  `minecraft:pig`.
- **A6 leash** — the sheep's `Leash` compound exists and its `X`/`Y`/`Z` equal
  the fence block coordinates from step 2; the `minecraft:leash_knot` entity is
  present at the same block.
- **A7 range** — every entity's `Pos` column is inside the radius-3 range
  requested by the export (no entity from a neighbouring chunk leaked in).
- **A8 no throw** — the export chat summary is complete (chunk count, missing
  chunks, file path, size) and the client log has no stack trace from
  `ClientEntitySnapshotter`.

Note for T17: until the T13 importer exists, A1–A8 are the whole proof. They are
file-level assertions, so they can run the moment the exporter does.

## 5. Stage B — import round-trip (needs T13)

Import the same `.cport` into a **fresh** flat world (new save), then:

```
/execute as @e[type=armor_stand] run data get entity @s ArmorItems[3]
/execute as @e[type=pig,limit=1] run data get entity @s CustomName
/execute as @e[type=pig,limit=1] run data get entity @s Health
/execute as @e[type=sheep,limit=1] run data get entity @s Leash
/execute if entity @a[name=!<mover>]      # expect "Test failed" (nobody but the mover)
```

Append the four `/data get` outputs and the `/execute if entity` result to
`roundtrip-nbt-dump.txt`, then repeat A1–A7 on the imported world (read back with
`/data get`, or with NBT export if available) into `roundtrip-assertions.txt`.

Screenshots through `minecraft-mod-mcp_screenshot_to_file`, then copy into
`qa/T17/entities/`:

1. `stand.png` — the stand with the helmet and sword.
2. `pig.png` — the pig with the visible name `Bacon`.
3. `sheep-leash.png` — the sheep at the fence post with the leash drawn.
4. `player-absent.png` — the chat showing the "Test failed" line of step 5
   (no entity matching `@a[name=!<mover>]`), plus the same for
   `/execute if entity @e[type=player,name=!<mover>]`.

## 6. Failure case — a heavily modded entity must not break the export

With a modded entity in range (the Touhou Maids entity from the plan's QA, or any
modded mob available in the T17 instance):

1. Summon it in range, export again.
2. Assert the export still completes (A8 passes) and the modded entity appears
   with `id` but without the mod's server-only fields.
3. If the mod's client object throws while being saved, assert exactly one
   `WARN` line naming the entity and a complete summary — never a crash.
4. Save the client log excerpt as `qa/T17/entities/maid.log`.

## 7. What this proves and what it cannot

It proves the four contract points of T8 from the outside: entities land in the
right chunk, the stand/pig/leash data that the client syncs survives, the leash
relationship is rebuilt from a live knot, and **no player entity is exported**.
It cannot prove anything about data the client never received (AI, loot tables,
server-only inventories); that ceiling is stated in `docs/fidelity.md` §2–§5 and
is not fixable by a client-side exporter.
