package com.chunkporter.core.world;

import java.util.Objects;
import java.util.Optional;

/**
 * D20 return decision used by the pause-menu dual buttons (T40).
 *
 * <p>Maps a persisted {@link SourceMark} to the concrete action the client has to
 * take: reconnect to a multiplayer server, or reopen a singleplayer save. This
 * class is pure Java so the decision (including the "no mark" case) can be
 * unit-tested without a running client.</p>
 *
 * <p>The absence of a mark means the current world was <em>not</em> created by an
 * import: the pause screen must stay pixel-identical to vanilla, so
 * {@link #from(Optional)} returns {@link Optional#empty()}.</p>
 */
public final class ReturnTarget {

    /** Which recovery path the mark points at. */
    public enum Kind {

        SERVER("server"),
        SAVE("save");

        private final String id;

        Kind(String id) {
            this.id = id;
        }

        /** Stable id, matching {@link SourceMark.Kind#id()}. */
        public String id() {
            return id;
        }
    }

    private final Kind kind;
    private final String name;
    private final String address;
    private final String saveName;

    private ReturnTarget(Kind kind, String name, String address, String saveName) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.name = Objects.requireNonNull(name, "name");
        this.address = address;
        this.saveName = saveName;
    }

    /**
     * Resolves the mark to a target.
     *
     * @return the target, or {@link Optional#empty()} when there is no mark (the
     *         world was not imported, or the mark could not be read)
     */
    public static Optional<ReturnTarget> from(Optional<SourceMark> mark) {
        Objects.requireNonNull(mark, "mark");
        return mark.isPresent() ? Optional.of(from(mark.get())) : Optional.<ReturnTarget>empty();
    }

    /**
     * Resolves an existing mark to a target. Never fails: a mark with a blank
     * address or save name still produces a target so the UI can offer the button
     * and the client can report a precise problem at click time.
     */
    public static ReturnTarget from(SourceMark mark) {
        Objects.requireNonNull(mark, "mark");
        if (mark.kind() == SourceMark.Kind.SERVER) {
            return new ReturnTarget(Kind.SERVER, mark.name(),
                    mark.address().orElse(""), null);
        }
        return new ReturnTarget(Kind.SAVE, mark.name(), null,
                mark.saveName().orElse(mark.name()));
    }

    public Kind kind() {
        return kind;
    }

    /** Display name of the source (server name or save-directory name). */
    public String name() {
        return name;
    }

    /** {@code host:port} for a server target; empty for a save target. */
    public Optional<String> address() {
        return Optional.ofNullable(address);
    }

    /** Save-directory name for a save target; empty for a server target. */
    public Optional<String> saveName() {
        return Optional.ofNullable(saveName);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ReturnTarget)) {
            return false;
        }
        ReturnTarget other = (ReturnTarget) o;
        return kind == other.kind
                && name.equals(other.name)
                && Objects.equals(address, other.address)
                && Objects.equals(saveName, other.saveName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, name, address, saveName);
    }

    @Override
    public String toString() {
        return "ReturnTarget(" + kind.id() + ", " + name
                + (address != null ? ", " + address : "")
                + (saveName != null ? ", " + saveName : "")
                + ")";
    }
}
