package art.arcane.optics.spi;

import art.arcane.optics.crossing.GravityFrame;
import art.arcane.optics.frame.AxisPermutation;

/**
 * Per-entity gravity frames kept as a ledger of relative turns. There is no absolute setter: every source turns the
 * current frame and clears only its own turns.
 */
public interface GravityAccess<E> {
    boolean supported(E entity);

    GravityFrame gravity(E entity);

    boolean turnLocal(E entity, String source, AxisPermutation rotation, int easeTicks);

    boolean turnWorld(E entity, String source, AxisPermutation rotation, int easeTicks);

    boolean clear(E entity, String source);

    boolean clearAll(E entity, String reason);
}
