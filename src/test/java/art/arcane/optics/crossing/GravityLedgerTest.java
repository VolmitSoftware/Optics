package art.arcane.optics.crossing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.math.Face;

final class GravityLedgerTest {
    private static final String ADAPT = "adapt:gravity_shift";
    private static final String PORTAL = "wormholes:portal";
    private static final AxisPermutation ABOUT_SOUTH = AxisPermutation.of(Face.U, Face.W, Face.S);
    private static final AxisPermutation ABOUT_UP = AxisPermutation.of(Face.S, Face.U, Face.W);

    @Test
    void oneTurnPutsDownOnTheEastWall() {
        GravityLedger ledger = GravityLedger.EMPTY.turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH);

        assertEquals(Face.E, ledger.frame().down());
    }

    @Test
    void sameAxisPortalAfterWallTurnEndsOnTheCeiling() {
        GravityLedger ledger = GravityLedger.EMPTY.turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH)
            .turn(PORTAL, GravityLedger.WORLD, ABOUT_SOUTH);

        assertEquals(Face.U, ledger.frame().down());
        assertEquals(2, ledger.turns().size());
    }

    @Test
    void differentAxisPortalAfterWallTurnEndsOnAThirdWall() {
        GravityLedger ledger = GravityLedger.EMPTY.turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH)
            .turn(PORTAL, GravityLedger.WORLD, ABOUT_UP);

        assertEquals(Face.S, ledger.frame().down());
    }

    @Test
    void wallToWallPortalKeepsTheWall() {
        GravityLedger wall = GravityLedger.EMPTY.turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH);
        GravityLedger ledger = wall.turn(PORTAL, GravityLedger.WORLD, AxisPermutation.IDENTITY);

        assertSame(wall, ledger);
        assertEquals(Face.E, ledger.frame().down());
    }

    @Test
    void clearingAdaptLeavesThePortalTurnOnTheWorldFrame() {
        GravityLedger ceiling = GravityLedger.EMPTY.turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH)
            .turn(PORTAL, GravityLedger.WORLD, ABOUT_SOUTH);

        GravityLedger cleared = ceiling.clear(ADAPT);

        assertEquals(Face.E, cleared.frame().down());
        assertEquals(List.of(new GravityLedger.Turn(PORTAL, GravityLedger.WORLD, ABOUT_SOUTH)), cleared.turns());
    }

    @Test
    void clearingTheOnlySourceReturnsToTheWorldFrame() {
        GravityLedger ledger = GravityLedger.EMPTY.turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH).clear(ADAPT);

        assertSame(GravityLedger.EMPTY, ledger);
        assertEquals(GravityFrame.WORLD, ledger.frame());
    }

    @Test
    void clearingFromTheMiddleRefoldsLaterTurnsInOrder() {
        GravityLedger ledger = GravityLedger.EMPTY.turn(PORTAL, GravityLedger.WORLD, ABOUT_UP)
            .turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH)
            .turn("addon:lift", GravityLedger.LOCAL, ABOUT_SOUTH);

        GravityLedger cleared = ledger.clear(ADAPT);

        GravityFrame expected = GravityLedger.apply(GravityLedger.apply(GravityFrame.WORLD, GravityLedger.WORLD, ABOUT_UP),
            GravityLedger.LOCAL, ABOUT_SOUTH);
        assertEquals(expected, cleared.frame());
        assertEquals(2, cleared.turns().size());
        assertFalse(cleared.contains(ADAPT));
    }

    @Test
    void consecutiveTurnsFromOneSourceMerge() {
        GravityLedger ledger = GravityLedger.EMPTY.turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH)
            .turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH);

        assertEquals(1, ledger.turns().size());
        assertEquals(Face.U, ledger.frame().down());
    }

    @Test
    void aTurnUndoneByItsInverseLeavesNothing() {
        GravityLedger ledger = GravityLedger.EMPTY.turn(PORTAL, GravityLedger.WORLD, ABOUT_SOUTH)
            .turn(PORTAL, GravityLedger.WORLD, ABOUT_SOUTH.inverse());

        assertTrue(ledger.isEmpty());
    }

    @Test
    void aLedgerThatFoldsToTheWorldFrameIsEmptied() {
        GravityLedger ledger = GravityLedger.EMPTY.turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH)
            .turn(PORTAL, GravityLedger.WORLD, ABOUT_SOUTH.inverse());

        assertSame(GravityLedger.EMPTY, ledger);
    }

    @Test
    void localAndWorldTurnsDifferOnceTheFrameIsTurned() {
        GravityLedger wall = GravityLedger.EMPTY.turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH);

        GravityFrame local = wall.turn("addon:test", GravityLedger.LOCAL, ABOUT_UP).frame();
        GravityFrame world = wall.turn("addon:test", GravityLedger.WORLD, ABOUT_UP).frame();

        assertEquals(Face.E, local.down());
        assertEquals(Face.S, world.down());
    }

    @Test
    void encodingRoundTripsEveryRotationAndKind() {
        GravityLedger ledger = GravityLedger.EMPTY;
        for (int index = 1; index < GravityRotations.COUNT; index += 5) {
            ledger = ledger.turn("addon:a" + index, index % 2, GravityRotations.rotation(index));
        }

        String encoded = ledger.encode();

        assertEquals(ledger, GravityLedger.decode(encoded));
        assertEquals(ledger.frame(), GravityLedger.decode(encoded).frame());
        assertTrue(encoded.startsWith(GravityLedger.FORMAT + ";"));
    }

    @Test
    void emptyLedgerEncodesAsTheFormatAlone() {
        assertEquals(String.valueOf(GravityLedger.FORMAT), GravityLedger.EMPTY.encode());
        assertSame(GravityLedger.EMPTY, GravityLedger.decode(GravityLedger.EMPTY.encode()));
    }

    @Test
    void savedLedgerDropsSourcesThatAreGone() {
        GravityLedger saved = GravityLedger.decode(GravityLedger.EMPTY.turn(ADAPT, GravityLedger.LOCAL, ABOUT_SOUTH)
            .turn(PORTAL, GravityLedger.WORLD, ABOUT_SOUTH).encode());

        GravityLedger loaded = saved.retain(source -> !source.startsWith("adapt:"));

        assertEquals(Face.E, loaded.frame().down());
    }

    @Test
    void decodeRejectsUnknownFormatsAndBadTurns() {
        assertThrows(IllegalArgumentException.class, () -> GravityLedger.decode("2;adapt:gravity_shift,0,1"));
        assertThrows(IllegalArgumentException.class, () -> GravityLedger.decode("1;adapt:gravity_shift,0"));
        assertThrows(IllegalArgumentException.class, () -> GravityLedger.decode("1;Not A Source,0,1"));
        assertThrows(IllegalArgumentException.class, () -> GravityLedger.decode("1;adapt:gravity_shift,2,1"));
        assertThrows(IllegalArgumentException.class, () -> GravityLedger.decode("1;adapt:gravity_shift,0,24"));
    }
}
