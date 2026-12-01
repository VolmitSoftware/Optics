package art.arcane.optics.crossing;

import java.util.Arrays;
import java.util.Objects;

import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.math.Face;

/**
 * Stable indices 0 to 23 for the proper rotations. The index is the image of down (D, U, N, S, E, W) times four plus the
 * position of the image of south among the faces perpendicular to that down, in the order S, N, E, W, U, D. It never
 * depends on {@link AxisPermutation#index()}, so saved ledgers and cross-copy calls keep their meaning.
 */
public final class GravityRotations {
    public static final int COUNT = 24;
    private static final Face[] DOWN_ORDER = {Face.D, Face.U, Face.N, Face.S, Face.E, Face.W};
    private static final Face[] SOUTH_ORDER = {Face.S, Face.N, Face.E, Face.W, Face.U, Face.D};
    private static final AxisPermutation[] ROTATIONS = new AxisPermutation[COUNT];
    private static final GravityFrame[] FRAMES = new GravityFrame[COUNT];
    private static final int[] INDEX_BY_PERMUTATION = new int[48];

    static {
        Arrays.fill(INDEX_BY_PERMUTATION, -1);
        for (int permutationIndex = 0; permutationIndex < 48; permutationIndex++) {
            AxisPermutation permutation = AxisPermutation.ofIndex(permutationIndex);
            if (permutation.reflects()) {
                continue;
            }
            int index = compute(permutation);
            ROTATIONS[index] = permutation;
            FRAMES[index] = permutation == AxisPermutation.IDENTITY ? GravityFrame.WORLD : new GravityFrame(permutation);
            INDEX_BY_PERMUTATION[permutationIndex] = index;
        }
    }

    private GravityRotations() {
    }

    public static int index(AxisPermutation rotation) {
        Objects.requireNonNull(rotation, "rotation");
        int index = INDEX_BY_PERMUTATION[rotation.index()];
        if (index < 0) {
            throw new IllegalArgumentException("Gravity turns must be rotations: " + rotation);
        }
        return index;
    }

    public static int index(GravityFrame frame) {
        return index(frame.orientation());
    }

    public static AxisPermutation rotation(int index) {
        require(index);
        return ROTATIONS[index];
    }

    public static GravityFrame frame(int index) {
        require(index);
        return FRAMES[index];
    }

    private static void require(int index) {
        if (index < 0 || index >= COUNT) {
            throw new IllegalArgumentException("Rotation index out of range: " + index);
        }
    }

    private static int compute(AxisPermutation rotation) {
        Face down = rotation.face(Face.D);
        Face south = rotation.face(Face.S);
        int downPosition = position(DOWN_ORDER, down);
        int southPosition = 0;
        for (Face candidate : SOUTH_ORDER) {
            if (candidate.axisIndex() == down.axisIndex()) {
                continue;
            }
            if (candidate == south) {
                return downPosition * 4 + southPosition;
            }
            southPosition++;
        }
        throw new IllegalStateException("South image is parallel to down: " + rotation);
    }

    private static int position(Face[] order, Face face) {
        for (int index = 0; index < order.length; index++) {
            if (order[index] == face) {
                return index;
            }
        }
        throw new IllegalStateException("Unknown face " + face);
    }
}
