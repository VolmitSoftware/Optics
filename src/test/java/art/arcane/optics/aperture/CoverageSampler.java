package art.arcane.optics.aperture;

/**
 * Estimates the screen fraction a region covers on an N by N pixel grid over device space. Each pixel is sampled at
 * its centre and four corners: a pixel whose five samples agree counts as wholly in or out, any other pixel counts by
 * its centre and adds its whole area to the error bound, since the true area inside it lies between none and all of it.
 */
final class CoverageSampler {
    @FunctionalInterface
    interface Region {
        boolean covers(double x, double y);
    }

    record Estimate(double fraction, double bound) {
    }

    private CoverageSampler() {
    }

    static Estimate estimate(int resolution, Region region) {
        boolean[] corners = new boolean[(resolution + 1) * (resolution + 1)];
        double step = 2.0D / resolution;
        for (int j = 0; j <= resolution; j++) {
            for (int i = 0; i <= resolution; i++) {
                corners[j * (resolution + 1) + i] = region.covers(-1.0D + i * step, -1.0D + j * step);
            }
        }
        long inside = 0L;
        long ambiguous = 0L;
        for (int j = 0; j < resolution; j++) {
            for (int i = 0; i < resolution; i++) {
                boolean centre = region.covers(-1.0D + (i + 0.5D) * step, -1.0D + (j + 0.5D) * step);
                int base = j * (resolution + 1) + i;
                boolean agree = corners[base] == centre && corners[base + 1] == centre
                    && corners[base + resolution + 1] == centre && corners[base + resolution + 2] == centre;
                if (centre) {
                    inside++;
                }
                if (!agree) {
                    ambiguous++;
                }
            }
        }
        double pixels = (double) resolution * resolution;
        return new Estimate(inside / pixels, ambiguous / pixels);
    }
}
