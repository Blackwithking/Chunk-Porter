/**
 * NeoForge 1.21.1 payload networking for the server-to-client {@code .cport}
 * transfer (T16). The protocol itself lives in {@code com.chunkporter.core.transfer};
 * this package carries encoded frames in {@code CustomPacketPayload}s registered
 * through {@code RegisterPayloadHandlersEvent} / {@code PayloadRegistrar}, enforces
 * the eight-frame ack window and ties the client receiver to the exports directory.
 */
package com.chunkporter.neoforge.network;
