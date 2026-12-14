package art.arcane.optics.interaction;

/**
 * Visual prediction for a staged action. The client can show the first stage immediately
 * and lead the last acknowledgement by one stage. Only the host can complete the action.
 */
public final class ProgressPreview {
    private final int stages;
    private int confirmed = -1;
    private float estimate;

    public ProgressPreview(int stages) {
        if (stages <= 0) {
            throw new IllegalArgumentException("Expected positive stage count");
        }
        this.stages = stages;
    }

    public void reset() {
        confirmed = -1;
        estimate = 0;
    }

    public void confirm(int stage) {
        if (stage < 0 || stage >= stages) {
            throw new IllegalArgumentException("Invalid confirmed stage");
        }
        confirmed = stage;
        estimate = Math.clamp(estimate, stage, stage + 1);
    }

    public void advance(float fraction) {
        if (Float.isFinite(fraction) && fraction > 0) {
            estimate = Math.min(Math.max(1, confirmed + 1), estimate + fraction * stages);
        }
    }

    public int stage() {
        return estimate == 0 && confirmed == -1 ? -1 : Math.min(Math.min(confirmed + 1, stages - 1), (int) estimate);
    }

    public boolean acknowledged() {
        return confirmed >= 0;
    }
}
