/**
 * Container content capture: the client-side "which container did the player
 * actually open, and what was in it" data source for the export preflight and
 * for merging {@code Items} into block-entity NBT.
 *
 * <p>Servers do not send container contents in chunk packets, so the only
 * faithful way for a client to learn them is to observe the container menus
 * the player opens. This package records those observations as
 * {@link com.chunkporter.core.container.ContainerSnapshot}s keyed by
 * {@link com.chunkporter.core.capture.CaptureSource} plus block position,
 * tracks whether each snapshot is still valid ("synced" marks) in
 * {@link com.chunkporter.core.container.ContainerMarks}, and decides which
 * block entities the preflight must list in
 * {@link com.chunkporter.core.container.PreflightRules}.</p>
 *
 * <p>The whole package is pure Java 8 with zero Minecraft dependencies, so it
 * can be reused by every loader module.</p>
 */
package com.chunkporter.core.container;
