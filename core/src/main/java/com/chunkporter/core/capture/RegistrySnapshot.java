package com.chunkporter.core.capture;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Map;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * An immutable snapshot of the client's numeric-id registries taken at packet
 * reception time.
 *
 * <p>The packet wire format stores block states and biomes as <em>numeric ids</em>.
 * Those ids are only meaningful against the registry that produced them, so every
 * {@link ChunkBaseline} carries the snapshot that was current when the packet
 * arrived. That is what lets a cache recorded in one session be decoded correctly
 * in another session (or after a datapack reload changed the id mapping).</p>
 *
 * <p>Layout: two dense arrays indexed by registry id — block-state id to
 * {@code (Name, Properties)} and biome id to a namespaced biome id string. One
 * snapshot instance is shared by every baseline captured while the registry is
 * unchanged; no per-chunk deep copy is made.</p>
 */
public final class RegistrySnapshot {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final String[] blockNames;
    private final NbtCompound[] blockProperties;
    private final String[] biomeNames;
    private final String hash;

    private RegistrySnapshot(String[] blockNames, NbtCompound[] blockProperties, String[] biomeNames) {
        this.blockNames = blockNames;
        this.blockProperties = blockProperties;
        this.biomeNames = biomeNames;
        this.hash = computeHash(blockNames, blockProperties, biomeNames);
    }

    /**
     * Builds a snapshot. Arrays are indexed by registry id and copied; a missing
     * property compound (a state with no properties) is {@code null}.
     */
    public static RegistrySnapshot of(String[] blockNames, NbtCompound[] blockProperties, String[] biomeNames) {
        if (blockNames == null || blockProperties == null || biomeNames == null) {
            throw new IllegalArgumentException("snapshot arrays must not be null");
        }
        if (blockNames.length != blockProperties.length) {
            throw new IllegalArgumentException("blockNames and blockProperties must have the same length ("
                    + blockNames.length + " != " + blockProperties.length + ")");
        }
        for (int i = 0; i < blockNames.length; i++) {
            if (blockNames[i] == null || blockNames[i].isEmpty()) {
                throw new IllegalArgumentException("block name for state id " + i + " is missing");
            }
        }
        for (int i = 0; i < biomeNames.length; i++) {
            if (biomeNames[i] == null || biomeNames[i].isEmpty()) {
                throw new IllegalArgumentException("biome name for id " + i + " is missing");
            }
        }
        return new RegistrySnapshot(blockNames.clone(), blockProperties.clone(), biomeNames.clone());
    }

    /** Number of block-state ids in the snapshot (dense, {@code 0..count-1}). */
    public int blockStateCount() {
        return blockNames.length;
    }

    /** Namespaced block id for a state id, or {@code null} when out of range. */
    public String blockName(int stateId) {
        return stateId >= 0 && stateId < blockNames.length ? blockNames[stateId] : null;
    }

    /**
     * The state's {@code Properties} compound ({@code {key: "value"}}), or
     * {@code null} when the state has no properties / the id is out of range.
     */
    public NbtCompound blockProperties(int stateId) {
        return stateId >= 0 && stateId < blockProperties.length ? blockProperties[stateId] : null;
    }

    /** Number of biome ids in the snapshot (dense, {@code 0..count-1}). */
    public int biomeCount() {
        return biomeNames.length;
    }

    /** Namespaced biome id for a numeric id, or {@code null} when out of range. */
    public String biomeName(int biomeId) {
        return biomeId >= 0 && biomeId < biomeNames.length ? biomeNames[biomeId] : null;
    }

    /**
     * Stable SHA-256 hex digest over the snapshot content. Two snapshots with the
     * same mapping produce the same hash; any mapping change produces a new one.
     * The hash is a diagnostic/cache reference, not a security primitive.
     */
    public String hash() {
        return hash;
    }

    /**
     * Serializes the snapshot as:
     * <pre>
     * BlockNames       TAG_List of TAG_String, index = state id
     * BlockProperties  TAG_List of TAG_Compound, index = state id (empty if none)
     * BiomeNames       TAG_List of TAG_String, index = biome id
     * </pre>
     */
    public NbtCompound toNbt() {
        NbtList names = new NbtList();
        NbtList properties = new NbtList();
        for (int i = 0; i < blockNames.length; i++) {
            names.add(new NbtString(blockNames[i]));
            NbtCompound props = blockProperties[i];
            properties.add(props == null ? new NbtCompound() : props);
        }
        NbtList biomes = new NbtList();
        for (String biomeName : biomeNames) {
            biomes.add(new NbtString(biomeName));
        }
        NbtCompound root = new NbtCompound();
        root.put("BlockNames", names);
        root.put("BlockProperties", properties);
        root.put("BiomeNames", biomes);
        return root;
    }

    public static RegistrySnapshot fromNbt(NbtCompound root) {
        NbtList nameList = NbtSupport.requireList(root, "BlockNames");
        NbtList propertyList = NbtSupport.requireList(root, "BlockProperties");
        NbtList biomeList = NbtSupport.requireList(root, "BiomeNames");
        if (nameList.size() != propertyList.size()) {
            throw new IllegalArgumentException("BlockNames and BlockProperties lengths differ ("
                    + nameList.size() + " != " + propertyList.size() + ")");
        }
        String[] names = new String[nameList.size()];
        NbtCompound[] properties = new NbtCompound[propertyList.size()];
        for (int i = 0; i < names.length; i++) {
            NbtTag name = nameList.get(i);
            if (!(name instanceof NbtString)) {
                throw new IllegalArgumentException("BlockNames[" + i + "] must be a TAG_String, found "
                        + NbtSupport.describe(name));
            }
            names[i] = ((NbtString) name).value();
            NbtCompound props = NbtSupport.requireListCompound(propertyList, i, "BlockProperties[" + i + "]");
            // A state without properties is serialized as an empty compound; normalize
            // back to null so the value object roundtrips to an equal snapshot.
            properties[i] = props.size() == 0 ? null : props;
        }
        String[] biomes = new String[biomeList.size()];
        for (int i = 0; i < biomes.length; i++) {
            NbtTag biome = biomeList.get(i);
            if (!(biome instanceof NbtString)) {
                throw new IllegalArgumentException("BiomeNames[" + i + "] must be a TAG_String, found "
                        + NbtSupport.describe(biome));
            }
            biomes[i] = ((NbtString) biome).value();
        }
        return of(names, properties, biomes);
    }

    private static String computeHash(String[] blockNames, NbtCompound[] blockProperties, String[] biomeNames) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", e);
        }
        for (int i = 0; i < blockNames.length; i++) {
            digest.update(blockNames[i].getBytes(UTF8));
            digest.update((byte) 0);
            NbtCompound props = blockProperties[i];
            if (props != null) {
                for (Map.Entry<String, NbtTag> entry : props.entries()) {
                    digest.update(entry.getKey().getBytes(UTF8));
                    digest.update((byte) '=');
                    if (entry.getValue() instanceof NbtString) {
                        digest.update(((NbtString) entry.getValue()).value().getBytes(UTF8));
                    }
                    digest.update((byte) ';');
                }
            }
            digest.update((byte) '\n');
        }
        digest.update((byte) 0);
        for (String biomeName : biomeNames) {
            digest.update(biomeName.getBytes(UTF8));
            digest.update((byte) '\n');
        }
        return toHex(digest.digest());
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RegistrySnapshot)) {
            return false;
        }
        RegistrySnapshot other = (RegistrySnapshot) o;
        return hash.equals(other.hash)
                && Arrays.equals(blockNames, other.blockNames)
                && Arrays.equals(blockProperties, other.blockProperties)
                && Arrays.equals(biomeNames, other.biomeNames);
    }

    @Override
    public int hashCode() {
        return hash.hashCode();
    }

    @Override
    public String toString() {
        return "RegistrySnapshot(" + blockNames.length + " block states, "
                + biomeNames.length + " biomes, hash=" + hash.substring(0, 12) + ")";
    }
}
