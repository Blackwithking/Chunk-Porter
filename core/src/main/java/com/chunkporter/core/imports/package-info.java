/**
 * The {@code --into-current} import's data-safety layer (T14): which save files an
 * import touches, the mandatory verified backup of exactly those files, and the
 * rollback that restores them.
 *
 * <p>Plain Java 8, no Minecraft classes - the Anvil save layout is a format
 * definition, not a loader detail, so every loader module (1.20.1 Forge today, the
 * later Fabric/NeoForge targets) can share one implementation and one test suite.</p>
 */
package com.chunkporter.core.imports;
