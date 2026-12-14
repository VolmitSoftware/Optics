package art.arcane.optics.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class MeshCrowdTest {
    @Test
    void oneStalledViewerCannotDelayTheOther127OrKeepTheirOwnOldSectionAfterCatchingUp() throws Exception {
        try (var crowd = new MeshCrowdBench(128, 48)) {
            int sections = crowd.load();
            assertEquals(sections, crowd.encodes());
            crowd.holdFirst(true);
            for (int i = 0; i < 6; i++) {
                assertEquals(1, crowd.edit(), "replacement should reach all responsive viewers in one tick");
                assertEquals(sections + i + 1, crowd.encodes(), "each new section should encode once");
            }
            assertEquals(1, crowd.edit("minecraft:gold_ore"));
            assertFalse(crowd.current(0));
            assertTrue(crowd.current(127));
            crowd.holdFirst(false);
            crowd.step();
            assertFalse(crowd.current(0));
            crowd.step();
            assertTrue(crowd.current(0));
            assertEquals(1, crowd.edit());
            assertEquals(sections + 8, crowd.encodes());
        }
    }
}
