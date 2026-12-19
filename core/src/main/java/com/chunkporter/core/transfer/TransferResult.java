package com.chunkporter.core.transfer;

/**
 * Outcome of a verified transfer: the file name that was announced, its exact
 * size and the SHA-256 that matched both ends of the stream.
 */
public final class TransferResult {

    private final String fileName;
    private final long byteSize;
    private final String sha256Hex;

    TransferResult(String fileName, long byteSize, String sha256Hex) {
        this.fileName = fileName;
        this.byteSize = byteSize;
        this.sha256Hex = sha256Hex;
    }

    public String fileName() {
        return fileName;
    }

    public long byteSize() {
        return byteSize;
    }

    public String sha256Hex() {
        return sha256Hex;
    }

    @Override
    public String toString() {
        return "TransferResult{" + fileName + ", " + byteSize + " bytes, "
                + sha256Hex + "}";
    }
}
