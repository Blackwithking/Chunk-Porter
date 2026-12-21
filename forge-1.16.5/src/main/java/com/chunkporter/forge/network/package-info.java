/**
 * Forge 1.20.1 networking for the server-to-client {@code .cport} transfer
 * (T16). The protocol itself lives in {@code com.chunkporter.core.transfer};
 * this package only carries encoded frames over a {@code SimpleChannel},
 * enforces the eight-frame ack window and ties the client receiver to the
 * exports directory.
 */
package com.chunkporter.forge.network;
