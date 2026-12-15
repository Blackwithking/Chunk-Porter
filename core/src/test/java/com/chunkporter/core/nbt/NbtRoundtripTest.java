package com.chunkporter.core.nbt;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.cport.CportFormatException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NbtRoundtripTest {

    private static NbtReader.Root roundtrip(String rootName, NbtCompound root) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtWriter.writeRoot(bytes, rootName, root);
        return NbtReader.readRoot(new ByteArrayInputStream(bytes.toByteArray()));
    }

    @Test
    void emptyCompoundRoundtrips() throws Exception {
        NbtCompound empty = new NbtCompound();
        NbtReader.Root back = roundtrip("Empty", empty);

        assertEquals("Empty", back.name());
        assertEquals(empty, back.compound());
        assertEquals(0, back.compound().size());
    }

    @Test
    void emptyListRoundtripsAsEndElementType() throws Exception {
        NbtCompound root = new NbtCompound();
        NbtList empty = new NbtList();
        root.put("empty", empty);

        NbtReader.Root back = roundtrip("R", root);
        NbtList readBack = (NbtList) back.compound().get("empty");

        assertTrue(readBack.isEmpty());
        // NBT wire rule: an empty list carries element type TAG_End (id 0)
        assertEquals(NbtType.END, readBack.elementType());
        assertEquals(empty, readBack);
    }

    @Test
    void byteArrayIntAndLongArraysRoundtrip() throws Exception {
        NbtCompound root = new NbtCompound();
        root.put("bytes", new NbtByteArray(new byte[] {0, -1, 127, -128, 42}));
        root.put("ints", new NbtIntArray(new int[] {Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE}));
        root.put("longs", new NbtLongArray(new long[] {Long.MIN_VALUE, -1L, 0L, Long.MAX_VALUE, 0x0F0F0F0F0F0F0F0FL}));

        NbtReader.Root back = roundtrip("R", root);
        assertEquals(root, back.compound());
    }

    @Test
    void nonAsciiStringsRoundtrip() throws Exception {
        // Written as backslash-u escapes so the test source is encoding-agnostic
        // (javac processes unicode escapes even inside comments, so never write a
        // bare backslash-u in prose).
        // Modified UTF-8 stores supplementary characters (emoji) as two
        // 3-byte surrogate sequences; readUTF/writeUTF must roundtrip them.
        String chinese = "\u4e2d\u6587";   // 中文
        String emoji = "\ud83d\ude00";      // 😀

        NbtCompound root = new NbtCompound();
        root.put("cn", new NbtString(chinese));
        root.put("emoji", new NbtString(emoji));
        root.put("mixed", new NbtString("hello " + chinese + " " + emoji + " world"));

        NbtReader.Root back = roundtrip("R", root);
        assertEquals(chinese, ((NbtString) back.compound().get("cn")).value());
        assertEquals(emoji, ((NbtString) back.compound().get("emoji")).value());
        assertEquals(root, back.compound());
    }

    @Test
    void allScalarTypesRoundtrip() throws Exception {
        NbtCompound root = new NbtCompound();
        root.put("b", new NbtByte((byte) -128));
        root.put("s", new NbtShort((short) -32768));
        root.put("i", new NbtInt(Integer.MIN_VALUE));
        root.put("l", new NbtLong(Long.MIN_VALUE));
        root.put("f", new NbtFloat(-0.5f));
        root.put("d", new NbtDouble(-1.25d));

        NbtReader.Root back = roundtrip("R", root);
        assertEquals(root, back.compound());
    }

    @Test
    void deeplyNestedCompoundRoundtrips() throws Exception {
        NbtCompound root = nested(100);
        NbtReader.Root back = roundtrip("R", root);
        assertEquals(root, back.compound());
    }

    @Test
    void nestingBeyondTheLimitIsRejected() throws Exception {
        NbtCompound root = nested(NbtReader.MAX_DEPTH + 100);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtWriter.writeRoot(bytes, "R", root);

        CportFormatException e = assertThrows(CportFormatException.class,
                () -> NbtReader.readRoot(new ByteArrayInputStream(bytes.toByteArray())));
        System.out.println("[corrupt] depth bomb -> " + e.getMessage());
        assertTrue(e.getMessage().contains("nesting"),
                "message should mention nesting but was: " + e.getMessage());
    }

    @Test
    void listHomogeneityIsEnforcedAtAddTime() {
        NbtList list = new NbtList();
        list.add(new NbtInt(1));
        assertThrows(IllegalArgumentException.class, () -> list.add(new NbtString("boom")));
    }

    private static NbtCompound nested(int depth) {
        NbtCompound root = new NbtCompound();
        NbtCompound current = root;
        for (int i = 1; i < depth; i++) {
            NbtCompound next = new NbtCompound();
            current.put("level" + i, next);
            current = next;
        }
        current.put("leaf", new NbtInt(42));
        return root;
    }
}
