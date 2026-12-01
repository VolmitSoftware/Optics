package art.arcane.optics.crossing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.math.Face;

final class GravityRotationsTest {
    @Test
    void indicesCoverTheTwentyFourRotationsOnce() {
        Set<AxisPermutation> seen = new HashSet<>();
        for (int index = 0; index < GravityRotations.COUNT; index++) {
            AxisPermutation rotation = GravityRotations.rotation(index);
            seen.add(rotation);
            assertEquals(index, GravityRotations.index(rotation));
            assertEquals(index, GravityRotations.index(GravityRotations.frame(index)));
        }
        assertEquals(24, seen.size());
    }

    @Test
    void indexIsFixedByDownAndSouth() {
        assertEquals(0, GravityRotations.index(AxisPermutation.IDENTITY));
        assertEquals(GravityFrame.WORLD, GravityRotations.frame(0));
        AxisPermutation ceiling = AxisPermutation.of(Face.W, Face.D, Face.S);
        assertEquals(4, GravityRotations.index(ceiling));
        AxisPermutation eastWall = AxisPermutation.of(Face.U, Face.W, Face.S);
        assertEquals(16, GravityRotations.index(eastWall));
    }

    @Test
    void reflectionsAndOutOfRangeIndicesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> GravityRotations.index(AxisPermutation.of(Face.W, Face.U, Face.S)));
        assertThrows(IllegalArgumentException.class, () -> GravityRotations.rotation(-1));
        assertThrows(IllegalArgumentException.class, () -> GravityRotations.rotation(24));
    }
}
