package art.arcane.optics.crossing;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import art.arcane.optics.frame.AxisPermutation;

/**
 * The ordered turns that make an entity's gravity frame. The frame is the turns folded in order from the world frame: a
 * world turn applies its rotation after the current frame, a local turn applies it inside the current frame.
 * Consecutive turns from one source and of one kind merge, and a ledger that folds to the world frame is emptied.
 */
public final class GravityLedger {
    public static final int WORLD = 0;
    public static final int LOCAL = 1;
    public static final int FORMAT = 1;
    public static final GravityLedger EMPTY = new GravityLedger(List.of(), GravityFrame.WORLD);
    private static final Pattern SOURCE = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private final List<Turn> turns;
    private final GravityFrame frame;

    private GravityLedger(List<Turn> turns, GravityFrame frame) {
        this.turns = turns;
        this.frame = frame;
    }

    public static GravityLedger of(List<Turn> turns) {
        GravityLedger ledger = EMPTY;
        for (Turn turn : turns) {
            ledger = ledger.turn(turn.source(), turn.kind(), turn.rotation());
        }
        return ledger;
    }

    public static void requireSource(String source) {
        Objects.requireNonNull(source, "source");
        if (!SOURCE.matcher(source).matches()) {
            throw new IllegalArgumentException("Gravity source must be a namespaced id: " + source);
        }
    }

    public static GravityFrame apply(GravityFrame frame, int kind, AxisPermutation rotation) {
        AxisPermutation orientation = switch (kind) {
            case WORLD -> rotation.compose(frame.orientation());
            case LOCAL -> frame.orientation().compose(rotation);
            default -> throw new IllegalArgumentException("Unknown turn kind: " + kind);
        };
        return GravityRotations.frame(GravityRotations.index(orientation));
    }

    public GravityFrame frame() {
        return frame;
    }

    public List<Turn> turns() {
        return turns;
    }

    public boolean isEmpty() {
        return turns.isEmpty();
    }

    public boolean contains(String source) {
        for (Turn turn : turns) {
            if (turn.source().equals(source)) {
                return true;
            }
        }
        return false;
    }

    public GravityLedger turn(String source, int kind, AxisPermutation rotation) {
        Turn next = new Turn(source, kind, rotation);
        if (rotation == AxisPermutation.IDENTITY) {
            return this;
        }
        List<Turn> updated = new ArrayList<>(turns);
        Turn last = updated.isEmpty() ? null : updated.getLast();
        if (last != null && last.source().equals(source) && last.kind() == kind) {
            AxisPermutation merged = kind == WORLD ? rotation.compose(last.rotation()) : last.rotation().compose(rotation);
            updated.removeLast();
            if (merged != AxisPermutation.IDENTITY) {
                updated.add(new Turn(source, kind, merged));
            }
        } else {
            updated.add(next);
        }
        return fold(updated);
    }

    public GravityLedger clear(String source) {
        return retain(candidate -> !candidate.equals(source));
    }

    public GravityLedger retain(Predicate<String> keep) {
        List<Turn> kept = new ArrayList<>(turns.size());
        for (Turn turn : turns) {
            if (keep.test(turn.source())) {
                kept.add(turn);
            }
        }
        return kept.size() == turns.size() ? this : of(kept);
    }

    public String encode() {
        StringBuilder builder = new StringBuilder().append(FORMAT);
        for (Turn turn : turns) {
            builder.append(';').append(turn.source()).append(',').append(turn.kind()).append(',')
                .append(GravityRotations.index(turn.rotation()));
        }
        return builder.toString();
    }

    public static GravityLedger decode(String encoded) {
        Objects.requireNonNull(encoded, "encoded");
        String[] parts = encoded.split(";", -1);
        int format;
        try {
            format = Integer.parseInt(parts[0]);
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("Gravity ledger has no format: " + encoded, failure);
        }
        if (format != FORMAT) {
            throw new IllegalArgumentException("Unsupported gravity ledger format " + format);
        }
        List<Turn> turns = new ArrayList<>(parts.length - 1);
        for (int index = 1; index < parts.length; index++) {
            String[] fields = parts[index].split(",", -1);
            if (fields.length != 3) {
                throw new IllegalArgumentException("Malformed gravity turn: " + parts[index]);
            }
            turns.add(new Turn(fields[0], Integer.parseInt(fields[1]), GravityRotations.rotation(Integer.parseInt(fields[2]))));
        }
        return of(turns);
    }

    private static GravityLedger fold(List<Turn> turns) {
        GravityFrame folded = GravityFrame.WORLD;
        for (Turn turn : turns) {
            folded = apply(folded, turn.kind(), turn.rotation());
        }
        if (folded.equals(GravityFrame.WORLD)) {
            return EMPTY;
        }
        return new GravityLedger(List.copyOf(turns), folded);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof GravityLedger ledger && ledger.turns.equals(turns);
    }

    @Override
    public int hashCode() {
        return turns.hashCode();
    }

    @Override
    public String toString() {
        return encode();
    }

    public record Turn(String source, int kind, AxisPermutation rotation) {
        public Turn {
            requireSource(source);
            Objects.requireNonNull(rotation, "rotation");
            if (kind != WORLD && kind != LOCAL) {
                throw new IllegalArgumentException("Unknown turn kind: " + kind);
            }
            if (rotation.reflects()) {
                throw new IllegalArgumentException("Gravity turns must be rotations: " + rotation);
            }
        }
    }
}
