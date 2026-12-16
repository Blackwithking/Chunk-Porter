package com.chunkporter.core.world;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import java.util.Objects;
import java.util.Optional;

/**
 * D20 return mark: where the user was when the import flow started.
 *
 * <p>Captured <em>before</em> the source session is closed, so the created world
 * can later offer "return to the source server or save" (T40). Two kinds exist:</p>
 *
 * <ul>
 *   <li>{@link Kind#SERVER} - multiplayer: the server's display name plus its
 *       {@code host:port} address.</li>
 *   <li>{@link Kind#SAVE} - singleplayer: the source save-directory name.</li>
 * </ul>
 *
 * <p>Wire shape (all values are TAG_String except {@code CapturedAt}):</p>
 *
 * <pre>{@code
 * { Kind: "server" | "save", Name, Address?, SaveName?, CapturedAt (TAG_Long) }
 * }</pre>
 *
 * <p>{@code Address} is present for {@link Kind#SERVER}; {@code SaveName} is
 * present for {@link Kind#SAVE}. This class is pure Java and has no Minecraft
 * dependency; the Forge side converts the compound to a vanilla tag for
 * persistence.</p>
 */
public final class SourceMark {

    /** What kind of source session the mark points at. */
    public enum Kind {

        SERVER("server"),
        SAVE("save");

        private final String id;

        Kind(String id) {
            this.id = id;
        }

        /** Stable wire id written to NBT. */
        public String id() {
            return id;
        }

        /**
         * Resolves a wire id.
         *
         * @throws IllegalArgumentException for an unknown id
         */
        public static Kind fromId(String id) {
            for (Kind kind : values()) {
                if (kind.id.equals(id)) {
                    return kind;
                }
            }
            throw new IllegalArgumentException("unknown source mark kind: " + id);
        }
    }

    private final Kind kind;
    private final String name;
    private final String address;
    private final String saveName;
    private final long capturedAtEpochMillis;

    private SourceMark(Kind kind, String name, String address, String saveName,
                       long capturedAtEpochMillis) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.name = Objects.requireNonNull(name, "name");
        this.address = address;
        this.saveName = saveName;
        this.capturedAtEpochMillis = capturedAtEpochMillis;
    }

    /** Multiplayer mark: server display name plus {@code host:port}. */
    public static SourceMark server(String name, String address, long capturedAtEpochMillis) {
        Objects.requireNonNull(address, "address");
        return new SourceMark(Kind.SERVER, name, address, null, capturedAtEpochMillis);
    }

    /** Singleplayer mark: the source save-directory name. */
    public static SourceMark save(String saveName, long capturedAtEpochMillis) {
        if (saveName == null || saveName.trim().isEmpty()) {
            throw new IllegalArgumentException("saveName must not be blank");
        }
        return new SourceMark(Kind.SAVE, saveName, null, saveName, capturedAtEpochMillis);
    }

    public Kind kind() {
        return kind;
    }

    /** Display name: server name, or the save-directory name for singleplayer. */
    public String name() {
        return name;
    }

    /** Server address ({@code host:port}) when {@link #kind()} is SERVER. */
    public Optional<String> address() {
        return Optional.ofNullable(address);
    }

    /** Source save-directory name when {@link #kind()} is SAVE. */
    public Optional<String> saveName() {
        return Optional.ofNullable(saveName);
    }

    public long capturedAtEpochMillis() {
        return capturedAtEpochMillis;
    }

    /** Serializes to the D20 wire shape described in the class javadoc. */
    public NbtCompound toNbt() {
        NbtCompound root = new NbtCompound();
        root.put("Kind", new NbtString(kind.id()));
        root.put("Name", new NbtString(name));
        if (address != null) {
            root.put("Address", new NbtString(address));
        }
        if (saveName != null) {
            root.put("SaveName", new NbtString(saveName));
        }
        root.put("CapturedAt", new NbtLong(capturedAtEpochMillis));
        return root;
    }

    /**
     * Reads the D20 wire shape.
     *
     * @throws IllegalArgumentException when a required field is missing or has
     *         the wrong type
     */
    public static SourceMark fromNbt(NbtCompound root) {
        Objects.requireNonNull(root, "root");
        Kind kind = Kind.fromId(requireString(root, "Kind"));
        String name = requireString(root, "Name");
        long capturedAt = requireLong(root, "CapturedAt");
        if (kind == Kind.SERVER) {
            return server(name, requireString(root, "Address"), capturedAt);
        }
        return save(requireString(root, "SaveName"), capturedAt);
    }

    private static String requireString(NbtCompound root, String key) {
        NbtTag tag = root.get(key);
        if (tag instanceof NbtString) {
            return ((NbtString) tag).value();
        }
        throw new IllegalArgumentException(key + " must be a TAG_String, found "
                + (tag == null ? "missing" : tag.type().toString()));
    }

    private static long requireLong(NbtCompound root, String key) {
        NbtTag tag = root.get(key);
        if (tag instanceof NbtLong) {
            return ((NbtLong) tag).value();
        }
        throw new IllegalArgumentException(key + " must be a TAG_Long, found "
                + (tag == null ? "missing" : tag.type().toString()));
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SourceMark)) {
            return false;
        }
        SourceMark other = (SourceMark) o;
        return capturedAtEpochMillis == other.capturedAtEpochMillis
                && kind == other.kind
                && name.equals(other.name)
                && Objects.equals(address, other.address)
                && Objects.equals(saveName, other.saveName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, name, address, saveName, capturedAtEpochMillis);
    }

    @Override
    public String toString() {
        return "SourceMark(" + kind.id() + ", " + name
                + (address != null ? ", " + address : "")
                + (saveName != null ? ", " + saveName : "")
                + ", " + capturedAtEpochMillis + ")";
    }
}
