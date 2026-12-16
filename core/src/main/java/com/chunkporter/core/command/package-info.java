/**
 * The client-local /chunkporter command grammar: tokenizing, flag arity
 * validation and stable error keys, with zero Minecraft dependency so the
 * whole contract is unit-testable. Loader glue (Forge event wiring,
 * dispatch to executors) lives in the loader modules.
 */
package com.chunkporter.core.command;
