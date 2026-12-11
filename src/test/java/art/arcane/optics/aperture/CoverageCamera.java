package art.arcane.optics.aperture;

import art.arcane.optics.math.Vec3d;

/**
 * A pinhole camera for coverage tests: an orthonormal basis (right may be mirrored), a symmetric projection in one of
 * the depth conventions the client uses, and a ray sampler that decides by plane intersection what the camera sees.
 */
record CoverageCamera(Vec3d eye, Vec3d right, Vec3d up, Vec3d back, double focal, double aspect, Projection projection) {
    static final double NEAR = 0.05D;
    static final double FAR = 1000.0D;

    enum Projection {
        STANDARD_NEGATIVE_ONE_TO_ONE(AperturePolygon.ClipDepth.NEGATIVE_ONE_TO_ONE, NEAR),
        STANDARD_ZERO_TO_ONE(AperturePolygon.ClipDepth.ZERO_TO_ONE, NEAR),
        REVERSED_ZERO_TO_ONE(AperturePolygon.ClipDepth.ZERO_TO_ONE, 0.0D),
        REVERSED_NEGATIVE_ONE_TO_ONE(AperturePolygon.ClipDepth.NEGATIVE_ONE_TO_ONE, 0.0D),
        STANDARD_DEPTH_AS_W(AperturePolygon.ClipDepth.ZERO_TO_ONE, 0.0D);

        final AperturePolygon.ClipDepth depth;
        final double visibleFrom;

        Projection(AperturePolygon.ClipDepth depth, double visibleFrom) {
            this.depth = depth;
            this.visibleFrom = visibleFrom;
        }
    }

    static CoverageCamera looking(Vec3d eye, Vec3d target, Vec3d upHint, double fovDegrees, double aspect, Projection projection) {
        Vec3d forward = target.subtract(eye).normalize();
        Vec3d right = forward.cross(upHint).normalize();
        Vec3d up = right.cross(forward);
        return new CoverageCamera(eye, right, up, forward.negate(), 1.0D / Math.tan(Math.toRadians(fovDegrees) * 0.5D), aspect, projection);
    }

    CoverageCamera mirrored() {
        return new CoverageCamera(eye, right.negate(), up, back, focal, aspect, projection);
    }

    CoverageCamera with(Projection other) {
        return new CoverageCamera(eye, right, up, back, focal, aspect, other);
    }

    AperturePolygon.ClipDepth depth() {
        return projection.depth;
    }

    /** The column-major view projection matrix. */
    double[] matrix() {
        double[] view = {
            right.x(), up.x(), back.x(), 0.0D,
            right.y(), up.y(), back.y(), 0.0D,
            right.z(), up.z(), back.z(), 0.0D,
            -right.dot(eye), -up.dot(eye), -back.dot(eye), 1.0D
        };
        double a;
        double b;
        switch (projection) {
            case STANDARD_NEGATIVE_ONE_TO_ONE -> {
                a = (FAR + NEAR) / (NEAR - FAR);
                b = 2.0D * FAR * NEAR / (NEAR - FAR);
            }
            case STANDARD_ZERO_TO_ONE -> {
                a = FAR / (NEAR - FAR);
                b = FAR * NEAR / (NEAR - FAR);
            }
            case REVERSED_ZERO_TO_ONE -> {
                a = 0.0D;
                b = NEAR;
            }
            case REVERSED_NEGATIVE_ONE_TO_ONE -> {
                a = 1.0D;
                b = 2.0D * NEAR;
            }
            default -> {
                a = -1.0D;
                b = 0.0D;
            }
        }
        double[] perspective = {
            focal / aspect, 0.0D, 0.0D, 0.0D,
            0.0D, focal, 0.0D, 0.0D,
            0.0D, 0.0D, a, -1.0D,
            0.0D, 0.0D, b, 0.0D
        };
        return multiply(perspective, view);
    }

    /** Whether the ray through device point (x, y) meets the open part of the aperture inside the visible depth range. */
    boolean sees(AperturePolygon aperture, double x, double y) {
        return sees(aperture, aperture::contains, x, y);
    }

    /** Whether the ray through device point (x, y) meets the aperture plane inside the region and the visible depth range. */
    boolean sees(AperturePolygon aperture, PlaneRegion region, double x, double y) {
        double viewX = x * aspect / focal;
        double viewY = y / focal;
        Vec3d direction = right.multiply(viewX).add(up.multiply(viewY)).subtract(back);
        AperturePolygon.Plane plane = aperture.plane();
        double along = plane.x() * direction.x() + plane.y() * direction.y() + plane.z() * direction.z();
        if (along == 0.0D) {
            return false;
        }
        double t = -plane.signedDistance(eye) / along;
        if (!(t > projection.visibleFrom) || t > FAR) {
            return false;
        }
        Vec3d hit = eye.add(direction.multiply(t));
        Vec3d origin = aperture.point(0.0D, 0.0D);
        Vec3d column = aperture.point(1.0D, 0.0D).subtract(origin);
        Vec3d row = aperture.point(0.0D, 1.0D).subtract(origin);
        Vec3d offset = hit.subtract(origin);
        return region.contains(offset.dot(column), offset.dot(row));
    }

    @FunctionalInterface
    interface PlaneRegion {
        boolean contains(double column, double row);
    }

    static double[] multiply(double[] left, double[] right) {
        double[] result = new double[16];
        for (int column = 0; column < 4; column++) {
            for (int row = 0; row < 4; row++) {
                double sum = 0.0D;
                for (int k = 0; k < 4; k++) {
                    sum += left[k * 4 + row] * right[column * 4 + k];
                }
                result[column * 4 + row] = sum;
            }
        }
        return result;
    }
}
