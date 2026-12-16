package com.chunkporter.core.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtString;
import org.junit.jupiter.api.Test;

class SourceMarkTest {

    @Test
    void serverMarkRoundtripsThroughNbt() {
        SourceMark mark = SourceMark.server("My Server", "play.example.com:25565", 1_767_000_000_000L);
        NbtCompound nbt = mark.toNbt();
        assertEquals("server", nbt.getString("Kind"));
        assertEquals("My Server", nbt.getString("Name"));
        assertEquals("play.example.com:25565", nbt.getString("Address"));
        assertFalse(nbt.contains("SaveName"));
        assertEquals(SourceMark.server("My Server", "play.example.com:25565", 1_767_000_000_000L),
                SourceMark.fromNbt(nbt));
    }

    @Test
    void saveMarkRoundtripsThroughNbt() {
        SourceMark mark = SourceMark.save("我的世界", 1_767_000_000_001L);
        NbtCompound nbt = mark.toNbt();
        assertEquals("save", nbt.getString("Kind"));
        assertEquals("我的世界", nbt.getString("Name"));
        assertEquals("我的世界", nbt.getString("SaveName"));
        assertFalse(nbt.contains("Address"));
        assertEquals(mark, SourceMark.fromNbt(nbt));
    }

    @Test
    void unknownKindIsRejected() {
        NbtCompound nbt = SourceMark.save("world", 1L).toNbt();
        nbt.put("Kind", new NbtString("realm"));
        assertThrows(IllegalArgumentException.class, () -> SourceMark.fromNbt(nbt));
    }

    @Test
    void missingRequiredFieldsAreRejected() {
        NbtCompound noAddress = SourceMark.server("s", "a:1", 1L).toNbt();
        noAddress.remove("Address");
        assertThrows(IllegalArgumentException.class, () -> SourceMark.fromNbt(noAddress));

        NbtCompound noSaveName = SourceMark.save("world", 1L).toNbt();
        noSaveName.remove("SaveName");
        assertThrows(IllegalArgumentException.class, () -> SourceMark.fromNbt(noSaveName));

        NbtCompound wrongType = SourceMark.save("world", 1L).toNbt();
        wrongType.put("CapturedAt", new NbtInt(7));
        assertThrows(IllegalArgumentException.class, () -> SourceMark.fromNbt(wrongType));
    }

    @Test
    void blankSaveNameIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> SourceMark.save("  ", 1L));
        assertThrows(IllegalArgumentException.class, () -> SourceMark.save(null, 1L));
    }
}
