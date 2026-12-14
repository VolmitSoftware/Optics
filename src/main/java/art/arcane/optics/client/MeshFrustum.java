package art.arcane.optics.client;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.shape.Bounds2;
import art.arcane.optics.stream.ViewStreamMessage.PortalAffine;
import art.arcane.optics.transform.Affine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Selects sections in the same space the renderer uses for an arbitrarily placed aperture. */
public final class MeshFrustum {
    private MeshFrustum() {}

    /** A stationary camera can still see an entirely new direction through a moving exit. */
    public static boolean changed(Vec3d previousEye, Vec3d eye, PortalAffine previous, PortalAffine current, long ticks) {
        if (previousEye == null || (previous == null) != (current == null)) {
            return true;
        }
        if (current != previous && ticks >= 2) {
            return true;
        }
        return ticks >= 8 && previousEye.distance(eye) > .5;
    }

    /**
     * The eye and aperture start in the source world. Terrain is stored on a cardinal grid
     * in mesh space. Transforming both through the exit keeps even grazing rays on that grid.
     */
    public static List<MeshPlan.Section> visible(ApertureDescriptor geometry, BlockBox bounds, Vec3d eye,
                                                 PortalAffine pose, OpticTransform destinationToMesh) {
        if (bounds.isEmpty()) {
            return List.of();
        }
        if (pose == null || destinationToMesh == null) {
            return MeshPlan.visible(geometry, bounds, eye);
        }
        Affine toMesh = Affine.of(destinationToMesh).compose(pose.sourceToDestination());
        Vec3d camera = toMesh.point(eye);
        Affine aperture = toMesh.compose(pose.apertureToSource());
        Bounds2 uv = geometry.shape().equals(pose.shape()) ? Bounds2.UNIT : pose.shape().shape().bounds();
        if (uv.isEmpty()) {
            return List.of();
        }
        Vec3d center = aperture.point(new Vec3d(uv.centerU(), uv.centerV(), 0));
        Vec3d u = aperture.vector(Vec3d.UNIT_X).multiply(uv.width() * .5);
        Vec3d v = aperture.vector(Vec3d.UNIT_Y).multiply(uv.height() * .5);
        // Leave room for movement between replans. The clipped opening itself is unchanged.
        double pad = geometry.aperturePadding() + .5;
        Vec3d ray = center.subtract(camera);
        Vec3d right = u.add(u.normalize().multiply(pad));
        Vec3d up = v.add(v.normalize().multiply(pad));
        Plane[] planes = Math.abs(ray.dot(u.cross(v).normalize())) < .05 ? new Plane[0] : new Plane[] {
            Plane.edge(ray.add(right), up, ray), Plane.edge(ray.subtract(right), up, ray),
            Plane.edge(ray.add(up), right, ray), Plane.edge(ray.subtract(up), right, ray)
        };
        return sections(bounds, camera, center, u, v, planes);
    }

    private static List<MeshPlan.Section> sections(BlockBox bounds, Vec3d eye, Vec3d center, Vec3d u, Vec3d v, Plane[] planes) {
        // Keep two sections around the exit warm for rapid turns and crossings.
        double nearX = 40 + Math.abs(u.x()) + Math.abs(v.x());
        double nearY = 40 + Math.abs(u.y()) + Math.abs(v.y());
        double nearZ = 40 + Math.abs(u.z()) + Math.abs(v.z());
        int minX = bounds.minX() >> 4;
        int maxX = bounds.maxX() >> 4;
        int first = Math.max(minX, (int) Math.ceil((center.x() - nearX - 8) / 16));
        int last = Math.min(maxX, (int) Math.floor((center.x() + nearX - 8) / 16));
        List<MeshPlan.Section> result = new ArrayList<>();
        // Intersect four half-spaces once per row. No per-section matrix or temporary box.
        for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++) {
            double cz = z * 16 + 8;
            double dz = cz - eye.z();
            for (int y = bounds.minY() >> 4; y <= bounds.maxY() >> 4; y++) {
                double cy = y * 16 + 8;
                double dy = cy - eye.y();
                int low = minX;
                int high = maxX;
                for (Plane plane : planes) {
                    double offset = plane.radius + plane.y * dy + plane.z * dz;
                    if (plane.x > 0) {
                        low = Math.max(low, (int) Math.ceil((eye.x() - 8 - offset / plane.x) / 16));
                    } else if (plane.x < 0) {
                        high = Math.min(high, (int) Math.floor((eye.x() - 8 - offset / plane.x) / 16));
                    } else if (offset < 0) {
                        low = maxX + 1;
                    }
                    if (low > high) {
                        break;
                    }
                }
                if (first <= last && Math.abs(cy - center.y()) <= nearY && Math.abs(cz - center.z()) <= nearZ) {
                    if (low > high) {
                        low = first;
                        high = last;
                    } else {
                        low = Math.min(low, first);
                        high = Math.max(high, last);
                    }
                }
                for (int x = low; x <= high; x++) {
                    double dx = x * 16 + 8 - eye.x();
                    result.add(new MeshPlan.Section(x, y, z, dx * dx + dy * dy + dz * dz));
                }
            }
        }
        result.sort(Comparator.comparingDouble(MeshPlan.Section::distance));
        return result;
    }

    private record Plane(double x, double y, double z, double radius) {
        static Plane edge(Vec3d edge, Vec3d tangent, Vec3d inside) {
            Vec3d n = edge.cross(tangent);
            if (n.dot(inside) < 0) {
                n = n.negate();
            }
            // Project the section half extent and an extra half section of safety onto the normal.
            return new Plane(n.x(), n.y(), n.z(), 16 * (Math.abs(n.x()) + Math.abs(n.y()) + Math.abs(n.z())));
        }
    }
}
