package com.chunkporter.core.nbt;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.cport.CportFormatException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wire-level corruption: each case hand-crafts bytes and asserts the reader
 * reports a {@link CportFormatException} naming the violation — an
 * {@code EOFException} must never leak out, and no partial compound is returned.
 * Each case prints the rejection message, which is captured as QA evidence.
 */
class NbtCorruptionTest {

    @Test
    void truncatedStreamIsRejected() throws Exception {
        byte[] full = validBytes();
        byte[] cut = Arrays.copyOf(full, (int) Math.ceil(full.length * 0.6));

        CportFormatException e = readExpectingFailure("truncated stream", cut);
        assertTrue(e.getMessage().contains("truncated"),
                "message should mention truncation but was: " + e.getMessage());
    }

    @Test
    void emptyStreamIsRejected() {
        CportFormatException e = readExpectingFailure("empty stream", new byte[0]);
        assertTrue(e.getMessage().contains("empty"),
                "message should mention the empty stream but was: " + e.getMessage());
    }

    @Test
    void rootTagMustBeCompound() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(bos);
        d.writeByte(3); // TAG_Int as root — illegal
        d.writeUTF("R");
        d.writeInt(5);

        CportFormatException e = readExpectingFailure("TAG_Int as root tag", bos.toByteArray());
        assertTrue(e.getMessage().contains("TAG_Compound"),
                "message should mention TAG_Compound but was: " + e.getMessage());
    }

    @Test
    void badTagIdInsideCompoundIsRejected() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(bos);
        d.writeByte(10); // TAG_Compound root
        d.writeUTF("R");
        d.writeByte(99); // entry tag id first — no tag has id 99
        d.writeUTF("x"); // entry name (never reached)

        CportFormatException e = readExpectingFailure("unknown tag id 99", bos.toByteArray());
        assertTrue(e.getMessage().contains("99"),
                "message should name the bad tag id but was: " + e.getMessage());
    }

    @Test
    void negativeListLengthIsRejected() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(bos);
        d.writeByte(10); // TAG_Compound root
        d.writeUTF("R");
        d.writeByte(9);  // TAG_List
        d.writeUTF("L"); // entry name
        d.writeByte(3);  // element type TAG_Int
        d.writeInt(-1); // negative length

        CportFormatException e = readExpectingFailure("negative list length", bos.toByteArray());
        assertTrue(e.getMessage().contains("negative list length: -1"),
                "message should name the negative list length but was: " + e.getMessage());
    }

    @Test
    void negativeArrayLengthIsRejected() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(bos);
        d.writeByte(10);  // TAG_Compound root
        d.writeUTF("R");
        d.writeByte(11); // TAG_Int_Array
        d.writeUTF("A"); // entry name
        d.writeInt(-3);  // negative length

        CportFormatException e = readExpectingFailure("negative int array length", bos.toByteArray());
        assertTrue(e.getMessage().contains("negative int array length: -3"),
                "message should name the negative array length but was: " + e.getMessage());
    }

    @Test
    void trailingGarbageAfterRootIsRejected() throws Exception {
        byte[] full = validBytes();
        byte[] withGarbage = Arrays.copyOf(full, full.length + 1);
        withGarbage[full.length] = 0x00;

        CportFormatException e = readExpectingFailure("trailing garbage after root", withGarbage);
        assertTrue(e.getMessage().contains("trailing garbage"),
                "message should mention trailing garbage but was: " + e.getMessage());
    }

    @Test
    void listOfEndWithPositiveLengthIsRejected() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(bos);
        d.writeByte(10); // TAG_Compound root
        d.writeUTF("R");
        d.writeByte(9);  // TAG_List
        d.writeUTF("L"); // entry name
        d.writeByte(0);  // element type TAG_End
        d.writeInt(3);   // ...but claims 3 elements

        CportFormatException e = readExpectingFailure("list of TAG_End with length 3", bos.toByteArray());
        assertTrue(e.getMessage().contains("TAG_End"),
                "message should mention TAG_End but was: " + e.getMessage());
    }

    private static CportFormatException readExpectingFailure(String what, byte[] bytes) {
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> NbtReader.readRoot(new ByteArrayInputStream(bytes)));
        System.out.println("[corrupt] " + what + " -> " + e.getMessage());
        return e;
    }

    private static byte[] validBytes() throws IOException, CportFormatException {
        NbtCompound root = new NbtCompound();
        root.put("a", new NbtInt(1));
        root.put("s", new NbtString("hello"));
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        NbtWriter.writeRoot(bos, "R", root);
        return bos.toByteArray();
    }
}
