package art.arcane.optics.render.table;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.frame.Similarity;
import art.arcane.optics.math.Box;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.recursion.ClientRecursionPlanner;

/**
 * Turns a recursion plan into projection table rows: the root aperture's projection and one row per
 * {@link ClientRecursionPlanner.NestedCone}.
 *
 * <p>Row order: rows are sorted by recursion depth, and within one depth they keep the plan's order. Every parent row
 * therefore precedes its children, each depth occupies one contiguous run of rows, and the same plan always yields the
 * same rows.
 *
 * <p>Frames follow the plan: a projection's aperture lives in the space its cone's {@code transform()} maps to the
 * root (identity for the root aperture), and the content seen through it lives in that space too, reflected by the
 * aperture's {@code mirrorTransform()} when it is a mirror. That content-to-root map is what the plan hands the
 * aperture's own children, and what the row's frame stores, after the environment's mesh-to-content map.
 */
public final class ProjectionTableBuilder {
    private ProjectionTableBuilder() {
    }

    /** Plans the root aperture's nested projections for {@code rootEye} and builds their rows. */
    public static List<ProjectionRow> build(ClientRecursionPlanner planner, ApertureDescriptor root, Vec3d rootEye,
                                            ProjectionEnvironment.Source environments) {
        return build(root, rootEye, planner.plan(root, rootEye.x(), rootEye.y(), rootEye.z()), environments);
    }

    /**
     * Builds the rows of a plan: row 0 is the root aperture's projection, the cones follow in depth order.
     *
     * @param cones the plan for {@code root} and {@code rootEye}, as {@link ClientRecursionPlanner#plan} returns it
     */
    public static List<ProjectionRow> build(ApertureDescriptor root, Vec3d rootEye, List<ClientRecursionPlanner.NestedCone> cones,
                                            ProjectionEnvironment.Source environments) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(rootEye, "rootEye");
        Objects.requireNonNull(environments, "environments");
        int count = Math.addExact(cones.size(), 1);
        int[] planDepth = new int[count];
        int[] planParent = new int[count];
        planParent[0] = ProjectionTable.NO_PARENT;
        int maxDepth = 0;
        for (ClientRecursionPlanner.NestedCone cone : cones) {
            maxDepth = Math.max(maxDepth, cone.depth());
        }
        int[] lastAtDepth = new int[maxDepth + 1];
        int deepest = 0;
        for (int index = 1; index < count; index++) {
            int depth = cones.get(index - 1).depth();
            if (depth < 1 || depth > deepest + 1) {
                throw new IllegalArgumentException("Cone " + (index - 1) + " at depth " + depth + " does not follow a cone of depth "
                    + (depth - 1) + "; the plan is not in planner order");
            }
            planDepth[index] = depth;
            planParent[index] = lastAtDepth[depth - 1];
            lastAtDepth[depth] = index;
            deepest = depth;
        }

        int[] planOfRow = new int[count];
        int[] rowOfPlan = new int[count];
        int[] start = new int[maxDepth + 2];
        for (int index = 0; index < count; index++) {
            start[planDepth[index] + 1]++;
        }
        for (int depth = 0; depth <= maxDepth; depth++) {
            start[depth + 1] += start[depth];
        }
        for (int index = 0; index < count; index++) {
            int row = start[planDepth[index]]++;
            planOfRow[row] = index;
            rowOfPlan[index] = row;
        }

        List<ProjectionRow> rows = new ArrayList<ProjectionRow>(count);
        for (int row = 0; row < count; row++) {
            int plan = planOfRow[row];
            ApertureDescriptor geometry = plan == 0 ? root : cones.get(plan - 1).geometry();
            OpticTransform geometryToRoot = plan == 0 ? OpticTransform.IDENTITY : cones.get(plan - 1).transform();
            OpticTransform contentToRoot = contentToRoot(geometry, geometryToRoot);
            int parent = plan == 0 ? ProjectionTable.NO_PARENT : rowOfPlan[planParent[plan]];
            ProjectionEnvironment environment = Objects.requireNonNull(environments.environment(
                new ProjectionEnvironment.PlannedProjection(row, parent, planDepth[plan], geometry, geometryToRoot, contentToRoot)),
                "environment");
            ProjectionFrame frame = frame(contentToRoot, environment.meshToContent(), rootEye);
            ProjectionRow.Vector clip = clip(geometry, geometryToRoot, rootEye);
            rows.add(new ProjectionRow(parent, planDepth[plan], environment.projectionId(), environment.lightmapSlot(), frame.affine(),
                frame.eye(), clip, environment.viewport(), environment.depthTransform(), environment.shade(), environment.fog(),
                environment.sky(), environment.feather(), viewClip(clip, frame.affine()), environment.apertureClip()));
        }
        return rows;
    }

    /** The map from the content seen through {@code geometry} to the root: its space's map, after its reflection for a mirror. */
    public static OpticTransform contentToRoot(ApertureDescriptor geometry, OpticTransform geometryToRoot) {
        return geometry.mirror() ? geometryToRoot.compose(geometry.mirrorTransform()) : geometryToRoot;
    }

    /**
     * The eye-relative frame of {@code contentToRoot} after {@code meshToContent}: the linear part {@code L} of the
     * composed map, the root eye {@code M} in mesh space, and the residual translation {@code A(M) - rootEye}, which is
     * zero up to rounding, so {@code root - rootEye = L (mesh - M) + t}.
     */
    static ProjectionFrame frame(OpticTransform contentToRoot, Similarity meshToContent, Vec3d rootEye) {
        double[] linear = new double[9];
        double[] content = new double[3];
        double[] root = new double[3];
        for (int column = 0; column < 3; column++) {
            meshToContent.vectorInto(column == 0 ? 1.0D : 0.0D, column == 1 ? 1.0D : 0.0D, column == 2 ? 1.0D : 0.0D, content);
            contentToRoot.vectorInto(content[0], content[1], content[2], root);
            linear[column] = root[0];
            linear[3 + column] = root[1];
            linear[6 + column] = root[2];
        }
        Vec3d eye = meshToContent.inverse().point(contentToRoot.inverse().point(rootEye));
        meshToContent.pointInto(eye.x(), eye.y(), eye.z(), content);
        contentToRoot.pointInto(content[0], content[1], content[2], root);
        ProjectionAffine affine = ProjectionAffine.of(
            linear[0], linear[1], linear[2], root[0] - rootEye.x(),
            linear[3], linear[4], linear[5], root[1] - rootEye.y(),
            linear[6], linear[7], linear[8], root[2] - rootEye.z());
        return new ProjectionFrame(affine, ProjectionRow.Eye.of(eye.x(), eye.y(), eye.z()));
    }

    /**
     * The aperture plane of {@code geometry} in root-eye-relative space, oriented so the root eye's side is positive:
     * {@code dot(n, p) + w} for {@code p = root - rootEye}, {@code w} the eye's distance from the plane.
     */
    public static ProjectionRow.Vector clip(ApertureDescriptor geometry, OpticTransform geometryToRoot, Vec3d rootEye) {
        Face facing = geometry.facingDirection();
        Box area = geometry.apertureArea();
        Vec3d center = area.center();
        int axis = facing.axisIndex();
        double plane = geometry.planeCoordinate();
        double[] point = {axis == 0 ? plane : center.x(), axis == 1 ? plane : center.y(), axis == 2 ? plane : center.z()};
        double[] normal = new double[3];
        geometryToRoot.vectorInto(facing.x(), facing.y(), facing.z(), normal);
        geometryToRoot.pointInto(point[0], point[1], point[2], point);
        double distance = normal[0] * (rootEye.x() - point[0]) + normal[1] * (rootEye.y() - point[1]) + normal[2] * (rootEye.z() - point[2]);
        double side = distance < 0.0D ? -1.0D : 1.0D;
        return new ProjectionRow.Vector((float) (side * normal[0]), (float) (side * normal[1]), (float) (side * normal[2]),
            (float) (side * distance));
    }

    /**
     * The plane {@code clip} of root-eye-relative space as a plane of the mesh-eye-relative space {@code frame} maps from:
     * for {@code root = L q + t}, {@code dot(n, L q + t) + w = dot(L^T n, q) + dot(n, t) + w}.
     */
    public static ProjectionRow.Vector viewClip(ProjectionRow.Vector clip, ProjectionAffine frame) {
        double[] normal = new double[3];
        double offset = clip.w();
        for (int row = 0; row < 3; row++) {
            double component = row == 0 ? clip.x() : row == 1 ? clip.y() : clip.z();
            for (int column = 0; column < 3; column++) {
                normal[column] += component * frame.get(row, column);
            }
            offset += component * frame.get(row, 3);
        }
        return new ProjectionRow.Vector((float) normal[0], (float) normal[1], (float) normal[2], (float) offset);
    }

    record ProjectionFrame(ProjectionAffine affine, ProjectionRow.Eye eye) {
    }
}
