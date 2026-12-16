# Entity Fidelity — What an Export Really Keeps

Chunk Porter builds the `Entities` list of each exported chunk from what the
**client** currently knows about the entities around the player. The client is
not the server: it holds only what the network sent it, and it holds it only
while the entity is tracked. This document states, per category, which fields
survive an export and which do not, and it names the boundaries that no code
change inside the exporter can remove.

The implementation is `ClientEntitySnapshotter` (Forge 1.20.1) on top of the
Minecraft-free selection rules in `com.chunkporter.core.entity.EntitySnapshotRules`;
the resulting compounds are the canonical `Entities` entries described in
`docs/cport-format.md` §7.1.

## 1. How a snapshot is built

1. Enumerate `ClientLevel#entitiesForRendering()` — the client's tracked entity
   storage. This is the entire universe of candidates: an entity the client is
   not tracking cannot be exported, no matter where it stands.
2. Drop every player (`entity instanceof Player`), unconditionally, before any
   other test. There is no opt-in and no way for a later filter to re-add one.
3. Drop non-root entities: a passenger is rebuilt inside its vehicle's
   `Passengers` list instead of being written as a top-level entry.
4. Drop entity types vanilla itself refuses to serialize
   (`EntityType#canSerialize()` false, e.g. lightning).
5. Keep only candidates whose **chunk column** is inside the export range.
6. For each survivor, call `Entity#saveWithoutId` — the exact serializer vanilla
   uses for chunk storage — then write `id` from `Entity#getEncodeId()` (that
   method does not write `id`, and `getEncodeId` is vanilla's own registry lookup
   that returns `null` for a type it refuses to serialize), discard the
   `Passengers` list it appended, and rebuild `Passengers` from the live
   passenger list under a depth cap (16) and a cycle guard.
7. Copy the result verbatim into the pure NBT model (`VanillaNbtConverter`). No
   data fixer runs; the entity travels with its source `DataVersion`, like the
   chunk around it.

`saveWithoutId` in 1.20.1 always writes `Pos`, `Motion`, `Rotation`,
`FallDistance`, `Fire`, `Air`, `OnGround`, `Invulnerable`, `PortalCooldown`,
`UUID`, the synced flags (`CustomName`, `Silent`, `NoGravity`, `Glowing`,
`TicksFrozen`, `HasVisualFire`, `CanUpdate`, `Tags`), Forge's `ForgeCaps` /
`ForgeData`, and each type's own `addAdditionalSaveData`. That shared part is
therefore always faithful; the per-type part is the subject of the rest of this
document.

## 2. The ceiling: what the client can ever know

Fields are exported if, and only if, they are either (a) written by
`saveWithoutId` from state the client keeps because the server synced it, or
(b) ticked locally and therefore approximately current. State that exists only
on the server — AI, loot tables, spawn bookkeeping, most container contents,
ownership, home positions — is simply not present in a client process and
cannot be read by any exporter, no matter how carefully written.

## 3. Per-category fidelity

"Full" means every field that decides how the entity looks and behaves to a
player round-trips. "Partial" names what is missing.

| Category | Fidelity | Kept | Not kept (becomes a default on import) |
|---|---|---|---|
| Item frames / glow item frames | ≈ full | `Pos`, `Facing`, `Item`, `ItemRotation`, `Invisible`, frame type (`id`) | `Fixed` (imports as a normal frame), `ItemDropChance` |
| Paintings | ≈ full | `Pos`, `Facing`, `variant`, `UUID` | nothing, provided the variant exists on the target (a missing modded variant falls back to vanilla's default painting, which can change the size and therefore the placement) |
| Armour stands | ≈ full | `Pos`, `Rotation`, `Pose`, `ArmorItems`, `HandItems`, `Small`, `ShowArms`, `Invisible`, `NoBasePlate`, `Marker` | `DisabledSlots` (imports with every slot editable), drop chances |
| Mobs (general) | partial | `id`, `Pos`, `Motion`, `Rotation`, `UUID`, `Health`, `ArmorItems`/`HandItems` and their contents, `CustomName`/`CustomNameVisible`, `Silent`, `NoGravity`, `Glowing`, `TicksFrozen`, `LeftHanded`, attribute base values and modifiers as last synced | AI goals and `NoAI` (imports active), `PersistenceRequired` (written as `false`, so a persistent mob may despawn), `CanPickUpLoot` (written as `false`), loot table and seed, `DeathLootTable`, spawn reason, drop chances, `Team`, owner/`Owner` UUID, potion effects (vanilla sends effect packets only to a *player* passenger, so a tracked mob has none), absorption, hurt/death timers, brain/memory data, home and hive positions, villager `Xp`/`Offers`/inventory, animal inventories (donkey chests, llama storage), furnace-minecart fuel |
| Sheep, cats, wolves, horses… | partial | every synced render flag: wool colour and sheared state, collar colour, saddle, chest flag, horse variant/armour, sitting, baby flag | taming owner UUID (a tamed wolf imports untamed), UUID of an owner or mount that is outside the range |
| Leashed mobs | partial | `Leash` when the holder is a fence knot (written as `X`/`Y`/`Z`) or a living entity (written as `UUID`) | the leash is resolved again on import; if the holder entity or knot was not exported, the leash has nothing to attach to and the mob imports unleashed |
| Vehicles and passengers | relationship rebuilt | the vehicle itself (boat type, minecart type, `Pos`, `Rotation`, `Motion`) and every in-range, non-player passenger as a nested entity, so the seating survives | a player passenger (never exported, the vehicle imports empty), a passenger outside the range (reference only, see §6), chest-minecart contents |
| Dropped items | partial | `Pos`, `Motion`, the `Item` stack | `PickupDelay`, `Thrower`, `Owner` |
| Modded entities | best effort | `id`, the shared fields above, and whatever the mod's own `addAdditionalSaveData` exposes on the client (`ForgeCaps` included) | every field the mod keeps server-side only; there is no generic way to reach them |
| Players | never | nothing | the entity is not exported at all |

## 4. Explicit boundaries

These are contract statements, not implementation notes. No exporter change can
lift them; the only honest fix is a different capture strategy (a server-side
exporter), which is out of scope for the client design.

> **Entities are captured live only: a chunk recorded in an earlier session
> contributes blocks but NO entities.**

A chunk that the client cached in an earlier session still has its block
packets, so its blocks, block entities, biomes and heightmaps can be written
even after the player walks away. Entities are not packet-cached the same way:
the exporter reads them from the live level, so an entity that was never
tracked while the export ran (or that has since been unloaded) is absent. The
chunk is still exported — with an empty or partial `Entities` list.

> **Player entities are never exported or imported.**

No player entity appears in a `.cport` file produced by this exporter, whether
it is the exporting player or anyone else online at the time. The player's UUID
may still appear *inside* another entity's data as a reference (a mob leashed to
a player, a tamed animal's owner): the reference is preserved, the entity is
not. A vehicle a player was riding is exported without its rider.

> **The export preflight does not cover entities (unlike containers they have no
> "open it to sync" equivalent).**

Containers can be made trustworthy by opening them, so the preflight can list
the ones that were never synced. There is no equivalent action for an entity's
server-only state: standing next to a mob does not make its AI or its inventory
arrive. The exporter therefore exports entities without a preflight warning and
this document is the disclosure; a missing `Entities` entry is not reported as
an export problem.

Two more limits follow from the same ceiling:

- An entity whose `id` is not registered on the target cannot be created; the
  importer's policy (not this exporter's) decides whether to skip it or warn.
- The snapshot is a flat list in client iteration order. The export pipeline
  places each compound in the chunk entry for its own `Pos` column — the same
  column the range test used — so a compound never lands in a chunk it does not
  belong to.

## 5. What an unreachable field becomes on import

The exporter writes nothing for a field it cannot see, and it writes the
client's value for a field that only the server ever sets. On import,
`readAdditionalSaveData` runs on whatever data it finds, and every tag it does
not find — or finds holding a client-side default — produces the default
behaviour. In practice:

| Field | Result after import |
|---|---|
| `NoAI` | `false` (the client always holds `false`) — the mob is active |
| `PersistenceRequired` | `false` — a mob that was persistent on the source server may despawn |
| `CanPickUpLoot` | `false` |
| `Health` (only missing for non-living entities) | the type's default maximum health |
| Loot table / `DeathLootTable` | the type's default loot table (or none) |
| `ArmorDropChances` / `HandDropChances` | the vanilla defaults (normal drops) |
| Potion effects | none |
| Owner / `Owner` UUID | no owner: a tamed animal imports untamed |
| `Team` | no team |
| Villager `Xp`, `Offers` | level-appropriate defaults from `VillagerData`; trades are regenerated, not restored |
| Container contents (donkey, llama, chest minecart) | empty |
| `Leash` to a holder that was not exported | the tag is ignored, the mob is unleashed |
| Modded-only fields | whatever the mod's `readAdditionalSaveData` defaults to |

This is a *defaulted* import, not a *corrupt* one: the entity appears in place,
with the right type, position, rotation, name, health and equipment, and with
the listed fields reset to vanilla defaults.

## 6. Vehicles, passengers, and the out-of-range passenger

Vanilla 1.20.1 stores a passenger inside its vehicle's `Passengers` list, so the
snapshotter does the same: it removes the list `saveWithoutId` produced and
rebuilds it from `Entity#getPassengers()`.

- **In-range passenger** — a non-player, non-removed passenger whose chunk
  column is inside the range is written as a full recursive compound, with its
  own synced data and its own passengers. Nesting is capped at 16 levels and an
  identity set stops a cyclic graph; a vehicle whose graph is cyclic or deeper
  than the cap is skipped as a whole rather than risking a stack overflow inside
  vanilla's own recursive save.
- **Player passenger** — skipped. The vehicle is exported, the rider is not.
- **Passenger outside the range** — the full entity is not written, because
  nesting it would make the importer spawn an entity *outside* the exported
  area. What is kept is the reference: a compound containing only
  `UUID` (no `id`, no `Pos`). Vanilla's `EntityType.create` needs an `id` to
  build anything, so a loader ignores the stub; tools reading the file can still
  see that the vehicle had a passenger, and a future importer may use the UUID
  to reattach a passenger that already exists in the destination world.

Nested compounds keep vanilla's own passenger convention for `Pos` (the
vehicle's X/Z, the passenger's own Y), and `saveWithoutId` may add a
`RootVehicle` reference. Both match what vanilla writes to disk for the same
stack, so an importer that handles vanilla chunks handles these unchanged.

## 7. Modded entities

A modded entity is exported through the same path as a vanilla one, which means
the result is exactly as good as the mod's client-side state:

- `id` comes from the registry key, so the type is identified by name.
- `ForgeCaps` is written by `saveWithoutId` from the mod's capability provider.
  Capabilities the mod only attaches on the server produce nothing.
- `addAdditionalSaveData` runs on the client object, so any field the mod
  serializes from synced data is kept, and any field it serializes from
  server-only state is written with its default.
- A modded entity that throws while being inspected is skipped with one `WARN`
  line; the rest of the export continues. This is why an export with a heavily
  modded entity present still succeeds and silently loses part of that entity's
  data — the boundary is the mod's client model, not Chunk Porter.

## 8. What travels verbatim

- `UUID` — preserved. Re-importing the same file twice, or into the world it
  came from, is a duplicate-UUID situation and is the importer's policy to
  handle.
- `DataVersion` — the source version travels with the entity compound, exactly
  like the chunk. The importer's data fixer decides what to rewrite.
- Unknown named fields inside a compound — the core NBT copy is verbatim, so a
  field this project does not know is preserved rather than dropped, as long as
  it is a valid NBT tag.

## 9. Verification status

The selection rules (`EntitySnapshotRules`) are unit-tested in `core`:
range-inclusive chunk bounds, exclusion-before-range ordering (the player can
never be re-added), `null` tolerance, and the passenger depth guard. The
Minecraft half — enumeration, `saveWithoutId`, `id` from the registry, the
passenger rebuild — requires a live client and is covered by the live QA
sequence recorded in `qa/T8/live-proof-plan.md`; that run is deferred to the
T17 automation harness together with the T13 importer it needs, as stated in
`qa/T8/DEFERRED-live-qa.txt`.
