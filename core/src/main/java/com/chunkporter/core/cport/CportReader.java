package com.chunkporter.core.cport;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Reads a {@code .cport} file into a {@link CportContainer}, fully validating it
 * first (see {@code docs/cport-format.md} §8): the stream must be one gzip member
 * holding one root compound named {@code "CPort"} with {@code FormatVersion = 1},
 * all required header strings present and non-empty, a known {@code RangeMode} and
 * {@code CoordMode}, the range integers of the active mode, and a {@code Chunks} list
 * of compounds each carrying {@code X}, {@code Z} and {@code Data}.
 *
 * <p>Any violation throws {@link CportFormatException} — never partial data, never a
 * leaked {@code EOFException}. Unknown fields inside a supported version are
 * ignored; byte-level trailing garbage after the root compound is rejected.</p>
 */
public final class CportReader {

    private CportReader() {
    }

    /**
     * Reads and validates a {@code .cport} file.
     *
     * @throws CportFormatException on every format violation (including truncation
     *         and non-gzip input)
     * @throws java.io.IOException on filesystem failures (e.g. the file does not
     *         exist) — corruption never surfaces as a bare IOException
     */
    public static CportContainer read(Path file) throws CportFormatException, IOException {
        Objects.requireNonNull(file, "file");

        NbtReader.Root root;
        try (InputStream fileIn = Files.newInputStream(file);
             GZIPInputStream gzip = new GZIPInputStream(fileIn, 8192)) {
            root = NbtReader.readRoot(gzip);
        } catch (ZipException e) {
            throw new CportFormatException("file is not a valid gzip stream: " + e.getMessage(), e);
        } catch (EOFException e) {
            throw new CportFormatException("truncated gzip stream: " + e.getMessage(), e);
        }
        return fromNbt(root);
    }

    private static CportContainer fromNbt(NbtReader.Root root) throws CportFormatException {
        if (!CportWriter.ROOT_NAME.equals(root.name())) {
            throw new CportFormatException("root compound must be named '" + CportWriter.ROOT_NAME
                    + "', found '" + root.name() + "'");
        }
        NbtCompound nbt = root.compound();

        int version = requireInt(nbt, "FormatVersion");
        if (version != CportHeader.FORMAT_VERSION) {
            throw new CportFormatException("unsupported FormatVersion " + version
                    + " (this reader supports FormatVersion " + CportHeader.FORMAT_VERSION + " only)");
        }

        String sourceMC = requireText(nbt, "SourceMC");
        String sourceLoader = requireText(nbt, "SourceLoader");
        String modFingerprint = requireText(nbt, "ModFingerprint");
        String dim = requireText(nbt, "Dim");
        String rangeMode = requireText(nbt, "RangeMode");
        String coordMode = requireCoordMode(requireText(nbt, "CoordMode"));

        CportHeader header;
        if (CportHeader.RANGE_MODE_RADIUS.equals(rangeMode)) {
            header = CportHeader.radius(sourceMC, sourceLoader, modFingerprint, dim,
                    requireInt(nbt, "CenterX"), requireInt(nbt, "CenterZ"),
                    requireInt(nbt, "Radius"), coordMode);
        } else if (CportHeader.RANGE_MODE_RECT.equals(rangeMode)) {
            header = CportHeader.rect(sourceMC, sourceLoader, modFingerprint, dim,
                    requireInt(nbt, "X1"), requireInt(nbt, "Z1"),
                    requireInt(nbt, "X2"), requireInt(nbt, "Z2"), coordMode);
        } else {
            throw new CportFormatException("unknown RangeMode '" + rangeMode
                    + "' (expected 'radius' or 'rect')");
        }

        NbtList chunks = requireList(nbt, "Chunks");
        CportContainer container = new CportContainer(header);
        for (int i = 0; i < chunks.size(); i++) {
            String where = "Chunks[" + i + "]";
            NbtTag entryTag = chunks.get(i);
            if (!(entryTag instanceof NbtCompound)) {
                throw new CportFormatException(where + " must be a TAG_Compound, found " + describe(entryTag));
            }
            NbtCompound entry = (NbtCompound) entryTag;
            NbtTag dataTag = entry.get("Data");
            if (!(dataTag instanceof NbtCompound)) {
                throw new CportFormatException(where + ".Data must be a TAG_Compound, found " + describe(dataTag));
            }
            int x = requireInt(entry, "X", where);
            int z = requireInt(entry, "Z", where);
            container.add(new ChunkEntry(x, z, (NbtCompound) dataTag));
        }
        return container;
    }

    private static int requireInt(NbtCompound compound, String key) throws CportFormatException {
        return requireInt(compound, key, key);
    }

    private static int requireInt(NbtCompound compound, String key, String where) throws CportFormatException {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtInt) {
            return ((NbtInt) tag).value();
        }
        throw new CportFormatException(where + " must be a TAG_Int, found " + describe(tag));
    }

    private static String requireText(NbtCompound compound, String key) throws CportFormatException {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtString) {
            String value = ((NbtString) tag).value();
            if (!value.isEmpty()) {
                return value;
            }
            throw new CportFormatException(key + " must be a non-empty string");
        }
        throw new CportFormatException(key + " must be a non-empty TAG_String, found " + describe(tag));
    }

    private static String requireCoordMode(String coordMode) throws CportFormatException {
        if (!CportHeader.COORD_MODE_ORIGINAL.equals(coordMode)
                && !CportHeader.COORD_MODE_ORIGIN.equals(coordMode)) {
            throw new CportFormatException("unknown CoordMode '" + coordMode
                    + "' (expected 'original' or 'origin')");
        }
        return coordMode;
    }

    private static NbtList requireList(NbtCompound compound, String key) throws CportFormatException {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtList) {
            return (NbtList) tag;
        }
        throw new CportFormatException(key + " must be a TAG_List, found " + describe(tag));
    }

    private static String describe(NbtTag tag) {
        return tag == null ? "missing" : tag.type().toString();
    }
}
