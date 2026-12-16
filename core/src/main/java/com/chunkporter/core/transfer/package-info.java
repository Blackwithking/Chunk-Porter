/**
 * Framed, ordered file transfer between a server export and a client import
 * (T16). Pure Java 8: the Forge/Fabric adapters carry {@link
 * com.chunkporter.core.transfer.TransferFrame#encode() encoded frames} over
 * their own channel, so the protocol, the strict assembler and the part-file
 * lifecycle are unit-testable without Minecraft.
 */
package com.chunkporter.core.transfer;
