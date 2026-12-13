package art.arcane.optics.stream;

import java.util.UUID;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.plate.PlateGrid;
import art.arcane.optics.plate.ViewPlate;
import art.arcane.optics.plate.ViewPlateBuilder;
import art.arcane.optics.plate.ViewPlateCache;
import art.arcane.optics.plate.ViewPlateKey;
import art.arcane.optics.view.WorldChangeTracker;

public final class PlateTestFixtures {
    private PlateTestFixtures() {
    }

    public static <B> ViewPlate<B> tracked(UUID portal, BlockBox box, UUID world, long version) {
        PlateGrid<B> grid = new PlateGrid.Writer<B>(box).finish();
        return new ViewPlate<B>(new ViewPlateKey(portal, box, false, 0, 0), grid, 0, 0, world, version,
            box.minX() >> 4, box.minZ() >> 4, (box.minX() + box.sizeX() - 1) >> 4,
            (box.minZ() + box.sizeZ() - 1) >> 4, ViewPlate.estimateBytes(grid), null);
    }

    /** Publishes the plate into a cache watching the tracker, so later changes under it mark it dirty. */
    public static <B> ViewPlateCache<B, String> watch(ViewPlate<B> plate, WorldChangeTracker tracker) {
        ViewPlateCache<B, String> cache = new ViewPlateCache<B, String>(tracker, job -> { });
        ViewPlateBuilder.Job<B, String> job = new ViewPlateBuilder.Job<B, String>(plate.key()) {
            @Override
            public boolean step(int cellBudget) {
                return true;
            }

            @Override
            public ViewPlate<B> result() {
                return plate;
            }
        };
        cache.current(plate.key(), plate.destinationRevision(), plate.transformRevision(), false, previous -> job);
        cache.publish(job, plate);
        return cache;
    }

    public static <B> ViewPlate<B> empty(ViewPlateKey key, BlockBox box) {
        PlateGrid<B> grid = new PlateGrid.Writer<B>(box).finish();
        return new ViewPlate<B>(key, grid, 0L, 0L, null, Long.MIN_VALUE, 0, 0, -1, -1, ViewPlate.estimateBytes(grid), null);
    }
}
