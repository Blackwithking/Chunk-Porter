package com.chunkporter.core.legacyid;

import java.util.List;
import java.util.Map;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtShort;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Reversible conversion of pre-flattening item NBT (1.7.10 – 1.12.2) to and from
 * the canonical legacy item representation defined for this era.
 *
 * <p>Pre-flattening items are stored as {@code id} (numeric TAG_Short in 1.12.2
 * chunk data, occasionally a string id late in the era for some tools), plus
 * {@code Damage} (TAG_Short — durabiliy or subtype semantics, decided by the item)
 * and {@code tag}. The plan forbids a lossy flattening into a modern item form:
 * Damage semantics are item-specific and a numeric id cannot be regenerated without
 * a registry. The canonical representation therefore keeps the item as a
 * <b>versioned legacy compound</b>:</p>
 *
 * <pre>
 * {
 *   cport_legacy_item: TAG_Int = 1,        // version marker of this representation
 *   raw_id: TAG_Short | TAG_String,        // the original id value, verbatim
 *   id: TAG_String,                        // resolved registry name; authoritative
 *                                          // for re-encoding on the target side
 *   Damage, Count, Slot, tag, ...          // every other field preserved verbatim
 * }
 * </pre>
 *
 * <p>A compound is recognized as a legacy item iff it carries an {@code id} tag
 * (short or string) <em>and</em> a {@code Damage} tag of type TAG_Short — the same
 * discriminator vanilla data uses; block entities also carry {@code id} but never a
 * short {@code Damage}. Recognition and conversion are recursive, so nested items
 * (shulker-style {@code tag.Items}, villager trades, armor on entities) are
 * converted too. Input trees are never mutated.</p>
 *
 * <p>On import, {@code fromCanonicalItem} rebuilds the legacy shape: the numeric id
 * is <b>re-encoded against the target instance registry</b> (never reused from the
 * source instance, registry orders differ between modpacks), an unknown name is
 * reported through the supplied encoder as {@code null} so the caller can batch it
 * into a missing-ids error. The rebuilt {@code id} tag is TAG_Short (numeric era
 * layout); a source item whose {@code raw_id} was already a string keeps its string
 * form, and numeric items whose source registry entry is unknown at export time are
 * reported by the resolver and rejected by the chunk adapter.</p>
 */
public final class LegacyItemCodec {

    /** Version marker written into every converted item compound. */
    public static final int LEGACY_ITEM_VERSION = 1;
    private static final String MARKER = "cport_legacy_item";
    private static final String RAW_ID = "raw_id";

    /** Resolves a numeric item id to its namespaced registry name. */
    public interface ItemIdResolver {
        /** @return the registry name, or {@code null} when the id is unknown */
        String name(int itemId);
    }

    /** Resolves a namespaced item name to the target instance's numeric id. */
    public interface ItemIdEncoder {
        /** @return the numeric id, or {@code null} when the name is unknown */
        Integer id(String itemName);
    }

    private LegacyItemCodec() {
    }

    /** True when the compound matches the legacy item discriminator. */
    public static boolean isLegacyItem(NbtCompound compound) {
        if (!compound.contains("id") || !compound.contains("Damage")) {
            return false;
        }
        NbtTag idTag = compound.get("id");
        if (!(idTag instanceof NbtShort) && !(idTag instanceof NbtString)) {
            return false;
        }
        return compound.get("Damage") instanceof NbtShort;
    }

    /** True when the compound is a converted canonical legacy item. */
    public static boolean isCanonicalLegacyItem(NbtCompound compound) {
        NbtTag marker = compound.get(MARKER);
        return marker instanceof NbtInt && ((NbtInt) marker).value() == LEGACY_ITEM_VERSION;
    }

    /**
     * Converts one legacy item compound into the canonical legacy representation.
     * The compound must satisfy {@link #isLegacyItem}. Unknown numeric ids are
     * collected into {@code missing} as "id" descriptors and an
     * {@link CportFormatException} is thrown by the caller after the full walk;
     * {@code path} names the item's location for the error message.
     */
    public static NbtCompound toCanonicalItem(NbtCompound item, ItemIdResolver resolver,
            String path, List<String> missing) {
        NbtTag idTag = item.get("id");
        NbtCompound out = new NbtCompound();
        // preserve every field except id (rebuilt) — recurse into values first
        for (Map.Entry<String, NbtTag> entry : item.entries()) {
            if ("id".equals(entry.getKey())) {
                continue;
            }
            out.put(entry.getKey(), convertTree(entry.getValue(), resolver, path, missing));
        }
        out.put(MARKER, new NbtInt(LEGACY_ITEM_VERSION));
        out.put(RAW_ID, idTag);
        String name;
        if (idTag instanceof NbtString) {
            name = ((NbtString) idTag).value();
        } else {
            int numericId = ((NbtShort) idTag).value() & 0xFFFF;
            if (resolver == null) {
                throw new IllegalArgumentException("resolver must not be null for numeric items");
            }
            name = resolver.name(numericId);
            if (name == null || name.isEmpty()) {
                missing.add(path + ": unknown numeric item id " + numericId);
                name = "unknown:" + numericId;
            }
        }
        out.put("id", new NbtString(name));
        return out;
    }

    /**
     * Converts a canonical legacy item back to the era item shape. Numeric ids are
     * resolved through {@code encoder} against the target registry; {@code null}
     * results are collected into {@code missing}. String-form raw ids are kept as
     * strings; numeric raw ids are re-encoded to TAG_Short.
     */
    public static NbtCompound fromCanonicalItem(NbtCompound item, ItemIdEncoder encoder,
            String path, List<String> missing) {
        NbtTag rawId = item.get(RAW_ID);
        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : item.entries()) {
            String key = entry.getKey();
            if (MARKER.equals(key) || RAW_ID.equals(key) || "id".equals(key)) {
                continue;
            }
            out.put(key, restoreTree(entry.getValue(), encoder, path, missing));
        }
        NbtTag rawIdTag = rawId;
        if (rawIdTag instanceof NbtString) {
            out.put("id", rawIdTag);
        } else if (rawIdTag instanceof NbtShort) {
            String name = item.getString("id");
            if (name == null || name.isEmpty()) {
                missing.add(path + ": canonical legacy item without a resolved name");
                out.put("id", new NbtShort((short) 0));
            } else {
                Integer numeric = encoder.id(name);
                if (numeric == null) {
                    missing.add(path + ": target registry has no item id for '" + name + "'");
                    out.put("id", new NbtShort((short) 0));
                } else if (numeric < 0 || numeric > Short.MAX_VALUE) {
                    missing.add(path + ": item id " + numeric + " for '" + name
                            + "' does not fit the era's short id range");
                    out.put("id", new NbtShort((short) 0));
                } else {
                    out.put("id", new NbtShort((short) numeric.intValue()));
                }
            }
        } else {
            missing.add(path + ": canonical legacy item has no usable raw_id");
            out.put("id", new NbtShort((short) 0));
        }
        return out;
    }

    /**
     * Walks a tree of block-entity / entity NBT and converts every legacy item
     * found. Compounds and lists are rebuilt; non-converting values are retained as
     * the same immutable tags.
     */
    public static NbtTag convertTree(NbtTag tag, ItemIdResolver resolver, String path,
            List<String> missing) {
        if (tag instanceof NbtCompound) {
            NbtCompound compound = (NbtCompound) tag;
            if (isLegacyItem(compound)) {
                return toCanonicalItem(compound, resolver, path, missing);
            }
            NbtCompound out = new NbtCompound();
            for (Map.Entry<String, NbtTag> entry : compound.entries()) {
                out.put(entry.getKey(), convertTree(entry.getValue(), resolver,
                        path + "." + entry.getKey(), missing));
            }
            return out;
        }
        if (tag instanceof NbtList) {
            return convertList((NbtList) tag, resolver, path, missing);
        }
        return tag;
    }

    /** Inverse of {@link #convertTree} for canonical inputs. */
    public static NbtTag restoreTree(NbtTag tag, ItemIdEncoder encoder, String path,
            List<String> missing) {
        if (tag instanceof NbtCompound) {
            NbtCompound compound = (NbtCompound) tag;
            if (isCanonicalLegacyItem(compound)) {
                return fromCanonicalItem(compound, encoder, path, missing);
            }
            NbtCompound out = new NbtCompound();
            for (Map.Entry<String, NbtTag> entry : compound.entries()) {
                out.put(entry.getKey(), restoreTree(entry.getValue(), encoder,
                        path + "." + entry.getKey(), missing));
            }
            return out;
        }
        if (tag instanceof NbtList) {
            return restoreList((NbtList) tag, encoder, path, missing);
        }
        return tag;
    }

    private static NbtList convertList(NbtList list, ItemIdResolver resolver, String path,
            List<String> missing) {
        NbtList out = new NbtList();
        for (int i = 0; i < list.size(); i++) {
            out.add(convertTree(list.get(i), resolver, path + "[" + i + "]", missing));
        }
        return out;
    }

    private static NbtList restoreList(NbtList list, ItemIdEncoder encoder, String path,
            List<String> missing) {
        NbtList out = new NbtList();
        for (int i = 0; i < list.size(); i++) {
            out.add(restoreTree(list.get(i), encoder, path + "[" + i + "]", missing));
        }
        return out;
    }
}
