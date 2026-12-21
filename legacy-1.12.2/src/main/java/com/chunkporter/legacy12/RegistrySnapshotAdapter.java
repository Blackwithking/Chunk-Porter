package com.chunkporter.legacy12;

import com.chunkporter.core.legacyid.LegacyItemCodec;
import com.chunkporter.core.legacyid.LegacyNumericCodec;
import com.chunkporter.core.legacyid.LegacyWireCodec;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

import net.minecraft.block.Block;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.Item;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Loader-side glue that snapshots the *live 1.12.2 registries* into the resolver
 * contracts defined by the pure-Java {@code core} module.
 *
 * <p>Export-side ({@link #STATE_RESOLVER}, {@link #ITEM_RESOLVER}): numeric block
 * id + metadata is expanded to the canonical {@code {Name, Properties}} form by
 * walking every {@code IBlockState} of every registered block via
 * {@link BlockStateContainer#getValidStates()} and mapping each state back to its
 * metadata with {@link Block#getMetaFromState}. This is the full state expansion —
 * not a bare id→name map — so facing, variant and subtypes survive. Numeric item
 * ids are resolved through the item registry.</p>
 *
 * <p>Import-side ({@link #STATE_ENCODER}, {@link #ITEM_ENCODER}, {@link
 * #BIOME_ENCODER}): canonical states are matched back against the target
 * instance's own registry so numeric ids are re-derived locally; anything the
 * target registry cannot produce is reported as {@code null} and collected by the
 * core codec into a single missing-ids error, so a corrupt chunk is never written.
 * </p>
 */
public final class RegistrySnapshotAdapter {

    /** Cached expansion of id+meta → canonical state, built once per session. */
    private static volatile Map<String, NbtCompound> stateTable;
    /** Cached expansion of canonical state key → {id, meta} (built lazily). */
    private static volatile Map<String, int[]> stateTableInverse;
    /** Cached 1.12 global state id → {id, meta} (capture side, built lazily). */
    private static volatile Map<Integer, int[]> globalStateTable;

    private RegistrySnapshotAdapter() {
    }

    /** Export: numeric block id + metadata → canonical {Name, Properties}. */
    public static final LegacyNumericCodec.StateResolver STATE_RESOLVER =
            new LegacyNumericCodec.StateResolver() {
                public NbtCompound state(int blockId, int meta) {
                    ensureTables();
                    return stateTable.get(blockId + ":" + meta);
                }
            };

    /** Export: numeric item id → namespaced item name. */
    public static final LegacyItemCodec.ItemIdResolver ITEM_RESOLVER =
            new LegacyItemCodec.ItemIdResolver() {
                public String name(int itemId) {
                    Item item = Item.REGISTRY.getObjectById(itemId);
                    if (item == null) {
                        return null;
                    }
                    ResourceLocation key = Item.REGISTRY.getNameForObject(item);
                    return key == null ? null : key.toString();
                }
            };

    /** Export: numeric biome id → namespaced biome name. */
    public static final LegacyNumericCodec.BiomeNameResolver BIOME_RESOLVER =
            new LegacyNumericCodec.BiomeNameResolver() {
                public String name(int biomeId) {
                    net.minecraft.world.biome.Biome biome =
                            net.minecraft.world.biome.Biome.getBiome(biomeId);
                    if (biome == null) {
                        return null;
                    }
                    ResourceLocation key = ForgeRegistries.BIOMES.getKey(biome);
                    return key == null ? null : key.toString();
                }
            };

    /** Import: canonical {Name, Properties} → target registry's numeric id + meta. */
    public static final LegacyNumericCodec.StateEncoder STATE_ENCODER =
            new LegacyNumericCodec.StateEncoder() {
                public int[] encode(String name, NbtCompound properties) {
                    ensureInverse();
                    return stateTableInverse.get(canonicalKey(name, properties));
                }
            };

    /** Import: namespaced item name → target registry's numeric item id. */
    public static final LegacyItemCodec.ItemIdEncoder ITEM_ENCODER =
            new LegacyItemCodec.ItemIdEncoder() {
                public Integer id(String itemName) {
                    ResourceLocation key = new ResourceLocation(itemName);
                    Item item = Item.REGISTRY.getObject(key);
                    if (item == null) {
                        return null;
                    }
                    int numeric = Item.REGISTRY.getIDForObject(item);
                    return numeric < 0 ? null : Integer.valueOf(numeric);
                }
            };

    /** Import: namespaced biome name → target registry's numeric biome id. */
    public static final LegacyNumericCodec.BiomeIdEncoder BIOME_ENCODER =
            new LegacyNumericCodec.BiomeIdEncoder() {
                public Integer id(String biomeName) {
                    ResourceLocation key = new ResourceLocation(biomeName);
                    net.minecraft.world.biome.Biome biome =
                            ForgeRegistries.BIOMES.getValue(key);
                    if (biome == null) {
                        return null;
                    }
                    int numeric = net.minecraft.world.biome.Biome.getIdForBiome(biome);
                    return numeric < 0 ? null : Integer.valueOf(numeric);
                }
            };

    /**
     * Capture: 1.12 global state id (the {@code Block.BLOCK_STATE_IDS} enumeration
     * the chunk packet palette carries) → this instance's {@code [blockId, meta]}.
     * Built from the live registries once per session, like the other tables.
     */
    public static final LegacyWireCodec.GlobalStateMapper GLOBAL_MAPPER =
            new LegacyWireCodec.GlobalStateMapper() {
                public int[] blockIdMeta(int globalStateId) {
                    ensureGlobalTable();
                    return globalStateTable.get(Integer.valueOf(globalStateId));
                }
            };

    // ------------------------------------------------------------------ tables

    /** Convenience count for the start-up log (block states in the snapshot). */
    public static synchronized int blockStateCount() {
        ensureTables();
        return stateTable.size();
    }

    /** Convenience count for the start-up log (registered items). */
    public static synchronized int itemCount() {
        int count = 0;
        for (Object o : Item.REGISTRY) {
            if (o != null) {
                count++;
            }
        }
        return count;
    }

    private static synchronized void ensureTables() {
        if (stateTable != null) {
            return;
        }
        buildTables();
    }

    private static synchronized void ensureInverse() {
        if (stateTableInverse != null) {
            return;
        }
        buildTables();
    }

    private static synchronized void ensureGlobalTable() {
        if (globalStateTable != null) {
            return;
        }
        Map<Integer, int[]> global = new LinkedHashMap<Integer, int[]>();
        for (Object obj : Block.REGISTRY) {
            Block block = (Block) obj;
            ResourceLocation key = Block.REGISTRY.getNameForObject(block);
            if (key == null) {
                continue;
            }
            int numericId = Block.REGISTRY.getIDForObject(block);
            if (numericId < 0) {
                continue;
            }
            for (IBlockState state : (java.util.Collection<IBlockState>)
                    block.getBlockState().getValidStates()) {
                int globalId = Block.BLOCK_STATE_IDS.get(state);
                global.put(Integer.valueOf(globalId),
                        new int[] { numericId, block.getMetaFromState(state) });
            }
        }
        globalStateTable = global;
    }

    private static void buildTables() {
        Map<String, NbtCompound> forward = new LinkedHashMap<String, NbtCompound>();
        Map<String, int[]> inverse = new LinkedHashMap<String, int[]>();
        for (Object obj : Block.REGISTRY) {
            Block block = (Block) obj;
            ResourceLocation key = Block.REGISTRY.getNameForObject(block);
            if (key == null) {
                continue;
            }
            String name = withDefaultNamespace(key.toString());
            int numericId = Block.REGISTRY.getIDForObject(block);
            if (numericId < 0) {
                continue;
            }
            for (IBlockState state : (java.util.Collection<IBlockState>)
                    block.getBlockState().getValidStates()) {
                int meta = block.getMetaFromState(state);
                NbtCompound canonical = canonicalState(name, block, state);
                forward.put(numericId + ":" + meta, canonical);
                inverse.put(canonicalKey(canonical.getString("Name"),
                        canonical.getCompound("Properties")), new int[] { numericId, meta });
            }
        }
        stateTable = forward;
        stateTableInverse = inverse;
    }

    /** Expands one IBlockState into the canonical {Name, Properties} compound. */
    private static NbtCompound canonicalState(String blockName, Block block, IBlockState state) {
        NbtCompound out = new NbtCompound().put("Name", new NbtString(blockName));
        java.util.Collection<IProperty<?>> props = state.getPropertyKeys();
        if (props != null && !props.isEmpty()) {
            NbtCompound properties = new NbtCompound();
            for (IProperty prop : props) {
                Object value = state.getValue(prop);
                String valueName = value == null ? "false" : value.toString().toLowerCase();
                properties.put(prop.getName(), new NbtString(valueName));
            }
            out.put("Properties", properties);
        }
        return out;
    }

    private static String canonicalKey(String name, NbtCompound properties) {
        StringBuilder sb = new StringBuilder(name);
        if (properties != null && properties.size() > 0) {
            java.util.TreeSet<String> parts = new java.util.TreeSet<String>();
            for (Map.Entry<String, com.chunkporter.core.nbt.NbtTag> e : properties.entries()) {
                parts.add(e.getKey() + "=" + ((NbtString) e.getValue()).value());
            }
            for (String p : parts) {
                sb.append('|').append(p);
            }
        }
        return sb.toString();
    }

    private static String withDefaultNamespace(String id) {
        return id.indexOf(':') >= 0 ? id : "minecraft:" + id;
    }
}
