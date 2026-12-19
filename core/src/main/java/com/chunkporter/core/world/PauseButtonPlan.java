package com.chunkporter.core.world;

import java.util.Objects;

/**
 * Geometry for the T40 pause-menu split.
 *
 * <p>The vanilla "Save and Quit to Title" button is replaced by two buttons that
 * together cover exactly the original rectangle: the <em>left</em> half is
 * {@code gui.chunkporter.return_to_source}, the <em>right</em> half keeps the
 * vanilla save-and-quit action. There is deliberately no gap, so the row looks
 * like one vanilla button that was cut in two.</p>
 *
 * <p>An odd width gives the extra pixel to the right half:
 * {@code left.width = width / 2} and {@code right.width = width - width / 2}.
 * This keeps {@code left.width + right.width == width} and
 * {@code right.x == left.x + left.width} for every width.</p>
 *
 * <p>Pure Java: the arithmetic is unit-tested in
 * {@code PauseButtonPlanTest}.</p>
 */
public final class PauseButtonPlan {

    private final Rect left;
    private final Rect right;

    private PauseButtonPlan(Rect left, Rect right) {
        this.left = left;
        this.right = right;
    }

    /**
     * Splits a button rectangle into its left (return) and right (vanilla) halves.
     *
     * @throws IllegalArgumentException when the rectangle cannot be split
     *         ({@code width < 2} or {@code height < 1})
     */
    public static PauseButtonPlan split(int x, int y, int width, int height) {
        if (width < 2) {
            throw new IllegalArgumentException("button width must be at least 2, got " + width);
        }
        if (height < 1) {
            throw new IllegalArgumentException("button height must be positive, got " + height);
        }
        int leftWidth = width / 2;
        Rect left = new Rect(x, y, leftWidth, height);
        Rect right = new Rect(x + leftWidth, y, width - leftWidth, height);
        return new PauseButtonPlan(left, right);
    }

    /** The new "Return to Server or World" button. */
    public Rect left() {
        return left;
    }

    /** The vanilla save-and-quit button, moved into the right half. */
    public Rect right() {
        return right;
    }

    @Override
    public String toString() {
        return "PauseButtonPlan(left=" + left + ", right=" + right + ")";
    }

    /** Immutable integer screen rectangle. */
    public static final class Rect {

        private final int x;
        private final int y;
        private final int width;
        private final int height;

        public Rect(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        public int x() {
            return x;
        }

        public int y() {
            return y;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Rect)) {
                return false;
            }
            Rect other = (Rect) o;
            return x == other.x && y == other.y
                    && width == other.width && height == other.height;
        }

        @Override
        public int hashCode() {
            return Objects.hash(x, y, width, height);
        }

        @Override
        public String toString() {
            return "{" + x + "," + y + " " + width + "x" + height + "}";
        }
    }
}
