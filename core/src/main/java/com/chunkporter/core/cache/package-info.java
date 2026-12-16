/**
 * The persistent recording cache (T5): a pure-Java disk store that receives the
 * recording layer's captured chunks and keeps them across game sessions.
 *
 * <p>Layout: {@code <root>/<encoded bucket>/<x>_<z>.nbt.gz} plus
 * {@code <root>/manifest.json}; one bucket directory per
 * {@link com.chunkporter.core.capture.CaptureSource} (source id + dimension).
 * Every write is atomic (temp file + move), corrupt files are skipped with a
 * warning instead of failing the session, and an unwritable cache root degrades
 * the repository to in-memory-only so capture never crashes the client.</p>
 */
package com.chunkporter.core.cache;
