package com.chunkporter.legacy7;

import java.util.LinkedHashMap;
import java.util.Map;

import com.chunkporter.core.legacyid.Legacy7SectionCodec;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtString;

import cpw.mods.fml.common.registry.FMLControlledNamespacedRegistry;
import cpw.mods.fml.common.registry.GameData;
import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.world.biome.BiomeGenBase;

/**
 * Builds the era registry tables the 1.7.10 conversion engine
 * ({@code Legacy7SectionCodec}) needs from the live 1.7.10 FML registries —
 * the 1.7.10 counterpart of legacy-1.12.2's {@code RegistrySnapshotAdapter}.
 *
 * <p><b>1.7.10 has no IBlockState system</b>: a block is a plain registered
 * object and the meaning of the 4-bit metadata lives in per-Block code, so
 * there is no queryable state expansion like T33's. The honest reversible
 * representation (docs/era-1.7.10.md §3) therefore keeps the raw metadata in
 * the canonical {@code cport_legacy_meta} marker instead of pretending a
 * {@code Properties} compound exists. A per-block metadata → properties era
 * table (log axis, slab type, ...) is a later enhancement on top of this
 * adapter; the round trip is already exact without it.</p>
 *
 * <p><b>Registry name shape.</b> The 1.7.10 FML registry gives vanilla blocks
 * and items their bare names ({@code stone}) and prefixes mod entries with the
 * {@code modid.} form; the adapter normalizes bare names to
 * {@code minecraft:<name>} so the canonical palette is namespaced everywhere.</p>
 */
public final class RegistrySnapshotAdapter {

    private RegistrySnapshotAdapter() {
    }

    // ---------------------------------------------------------------- export

    /**
     * Export-side state resolver: numeric block id + raw metadata → canonical
     * palette entry carrying {@code cport_legacy_meta}. Unknown ids return
     * {@code null} and are batched into the conversion's missing-ids error by
     * the core codec.
     */
    public static Legacy7SectionCodec.StateResolver exportStateResolver() {
        final FMLControlledNamespacedRegistry<Block> blocks = GameData.getBlockRegistry();
        return new Legacy7SectionCodec.StateResolver() {
            public NbtCompound state(int blockId, int meta) {
                Block block = blocks.getObjectById(blockId);
                if (block == null) {
                    return null;
                }
                String name = namespaced(blocks.getNameForObject(block));
                if (name == null) {
                    return null;
                }
                NbtCompound entry = new NbtCompound().put("Name", new NbtString(name));
                entry.put(Legacy7SectionCodec.LEGACY_META_KEY, new NbtInt(meta & 0xF));
                return entry;
            }
        };
    }

    /** Export-side item resolver: numeric item id → registry name. */
    public static LegacyItemResolver exportItemResolver() {
        final FMLControlledNamespacedRegistry<Item> items = GameData.getItemRegistry();
        return new LegacyItemResolver() {
            public String name(int itemId) {
                Item item = items.getObjectById(itemId);
                if (item == null) {
                    return null;
                }
                return namespaced(items.getNameForObject(item));
            }
        };
    }

    /** Export-side biome resolver: numeric biome id → biome name. */
    public static LegacyNumericBiomeResolver exportBiomeResolver() {
        return new LegacyNumericBiomeResolver() {
            public String name(int biomeId) {
                BiomeGenBase[] biomes = BiomeGenBase.getBiomeGenArray();
                if (biomeId < 0 || biomeId >= biomes.length) {
                    return null;
                }
                BiomeGenBase biome = biomes[biomeId];
                return biome == null ? null : biome.biomeName;
            }
        };
    }

    // ---------------------------------------------------------------- import

    /**
     * Import-side state encoder for the <b>target instance</b> registry. The
     * raw {@code cport_legacy_meta} marker rides back unchanged (exact metadata,
     * no re-derivation); a fully expanded entry without the marker encodes with
     * metadata 0 until a per-block era table supplies real mappings.
     */
    public static Legacy7SectionCodec.StateEncoder importStateEncoder() {
        final FMLControlledNamespacedRegistry<Block> blocks = GameData.getBlockRegistry();
        return new Legacy7SectionCodec.StateEncoder() {
            public int[] encode(String name, NbtCompound properties, int legacyMeta) {
                Block block = blocks.getObject(name);
                if (block == null) {
                    return null;
                }
                int id = blocks.getIDForObject(block);
                return new int[] { id, legacyMeta >= 0 ? legacyMeta : 0 };
            }
        };
    }

    /** Import-side item encoder: registry name → target instance numeric id. */
    public static LegacyItemEncoder importItemEncoder() {
        final FMLControlledNamespacedRegistry<Item> items = GameData.getItemRegistry();
        return new LegacyItemEncoder() {
            public Integer id(String itemName) {
                Item item = items.getObject(itemName);
                return item == null ? null : Integer.valueOf(items.getIDForObject(item));
            }
        };
    }

    /** Import-side biome encoder: biome name → target numeric id. */
    public static LegacyBiomeIdEncoder importBiomeEncoder() {
        return new LegacyBiomeIdEncoder() {
            public Integer id(String biomeName) {
                BiomeGenBase[] biomes = BiomeGenBase.getBiomeGenArray();
                for (int i = 0; i < biomes.length; i++) {
                    BiomeGenBase biome = biomes[i];
                    if (biome != null && biomeName.equals(biome.biomeName)) {
                        return Integer.valueOf(i);
                    }
                }
                return null;
            }
        };
    }

    /** Bare 1.7.10 registry name → namespaced canonical name. */
    static String namespaced(String registryName) {
        if (registryName == null || registryName.isEmpty()) {
            return null;
        }
        if (registryName.indexOf(':') >= 0) {
            return registryName;
        }
        return "minecraft:" + registryName;
    }

    // era resolver interfaces (avoid hard 1.7.10 types in core-facing signatures)

    /** Numeric item id → registry name, or null when unknown. */
    public interface LegacyItemResolver {
        String name(int itemId);
    }

    /** Registry name → target instance numeric item id, or null when unknown. */
    public interface LegacyItemEncoder {
        Integer id(String itemName);
    }

    /** Numeric biome id → biome name, or null when unknown. */
    public interface LegacyNumericBiomeResolver {
        String name(int biomeId);
    }

    /** Biome name → target numeric biome id, or null when unknown. */
    public interface LegacyBiomeIdEncoder {
        Integer id(String biomeName);
    }
}
