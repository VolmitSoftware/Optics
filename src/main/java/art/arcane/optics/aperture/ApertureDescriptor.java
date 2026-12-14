package art.arcane.optics.aperture;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import art.arcane.optics.internal.shape.Placement;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.frame.Frame;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.frame.QuarterTurn;
import art.arcane.optics.claim.BlockClaim;
import art.arcane.optics.math.Box;
import art.arcane.optics.math.Face;
import art.arcane.optics.shape.PlaneShape;
import art.arcane.optics.shape.PlaneTransform;
import art.arcane.optics.shape.ShapeDescriptor;

public record ApertureDescriptor(int originX,
                                   int originY,
                                   int originZ,
                                   int facing,
                                   boolean frontSide,
                                   int quarterTurns,
                                   boolean mirror,
                                   int apertureWidth,
                                   int apertureHeight,
                                   long[] apertureMask,
                                   ShapeDescriptor shape,
                                   float nearPlanePadding,
                                   float aperturePadding,
                                   float frustumCullingRatio,
                                   int depthBlocks,
                                   int recursionDepth,
                                   int blackoutPolicy,
                                   int blackoutState,
                                   int maskAirPolicy,
                                   int lightingPolicy,
                                   int fidelityFlags,
                                   int kind,
                                   double planeOffset,
                                   int parentPortalKey,
                                   long targetIdentity,
                                   List<ApertureDescriptor> nested) {
    public static final int MAX_KIND = 0xFF;
    public static final int FIDELITY_DISPLAY_ENTITIES = 1;
    public static final int FIDELITY_LIGHTING = 1 << 1;
    public static final int FIDELITY_WEATHER = 1 << 2;
    public static final int FIDELITY_SOUNDS = 1 << 3;
    public static final int BLACKOUT_OFF = 0;
    public static final int BLACKOUT_SHELL = 1;
    public static final int BLACKOUT_SHELL_AND_BURIED = 2;
    public static final int MASK_AIR_PROJECT = 0;
    public static final int MASK_AIR_KEEP_REAL = 1;
    public static final int MAX_APERTURE_EDGE = 0xFFFF;
    public static final int MAX_DEPTH_BLOCKS = 0xFFFF;
    public static final int MAX_APERTURE_CELLS = 1 << 20;
    private static final Face[] DIRECTIONS = Face.values();
    private static final BlockClaim.LightingPolicy[] LIGHTING_POLICIES = BlockClaim.LightingPolicy.values();
    private static final double BLOCK_EXTENT = 0.999D;

    public ApertureDescriptor {
        Objects.requireNonNull(apertureMask, "apertureMask");
        shape = shape == null ? ShapeDescriptor.FULL : shape;
        nested = nested == null ? List.of() : List.copyOf(nested);
    }

    public static Optional<ApertureDescriptor> fromPortal(Source source) {
        Objects.requireNonNull(source, "source");
        CellAperture aperture = Objects.requireNonNull(source.aperture(), "aperture");
        Frame frame = Objects.requireNonNull(source.frame(), "frame");
        Box area = aperture.getArea();
        if (area == null) {
            return Optional.empty();
        }
        int[] min = {(int) Math.floor(area.getXa()), (int) Math.floor(area.getYa()), (int) Math.floor(area.getZa())};
        int[] max = {(int) Math.floor(area.getXb()), (int) Math.floor(area.getYb()), (int) Math.floor(area.getZb())};
        Face normal = frame.getNormal();
        Frame canonical = Frame.canonical(normal);
        int normalAxis = normal.axisIndex();
        int columnAxis = canonical.getRight().axisIndex();
        int rowAxis = canonical.getUp().axisIndex();
        int frameTurns = quarterTurnsFrom(canonical, frame);
        long width = (long) max[columnAxis] - min[columnAxis] + 1L;
        long height = (long) max[rowAxis] - min[rowAxis] + 1L;
        if (max[normalAxis] != min[normalAxis] || frameTurns < 0
            || width < 1L || height < 1L || width > MAX_APERTURE_EDGE || height > MAX_APERTURE_EDGE
            || width * height > MAX_APERTURE_CELLS
            || source.depthBlocks() < 0 || source.depthBlocks() > MAX_DEPTH_BLOCKS
            || source.mirrorQuarterTurns() < 0 || source.mirrorQuarterTurns() > 3) {
            return Optional.empty();
        }
        int columns = (int) width;
        int rows = (int) height;
        boolean[] open = new boolean[columns * rows];
        int[] cell = new int[3];
        cell[normalAxis] = min[normalAxis];
        for (int row = 0; row < rows; row++) {
            cell[rowAxis] = min[rowAxis] + row;
            for (int column = 0; column < columns; column++) {
                cell[columnAxis] = min[columnAxis] + column;
                open[(row * columns) + column] = aperture.containsBlock(cell[0], cell[1], cell[2]);
            }
        }
        BlockClaim.LightingPolicy lighting = source.lightingPolicy() == null
            ? BlockClaim.LightingPolicy.LOCAL
            : source.lightingPolicy();
        return Optional.of(new ApertureDescriptor(min[0], min[1], min[2], normal.ordinal(), source.frontSide(),
            packQuarterTurns(frameTurns, source.mirror() ? source.mirrorQuarterTurns() : 0), source.mirror(),
            columns, rows, apertureMask(columns, rows, open), source.shape(),
            (float) source.nearPlanePadding(), (float) source.aperturePadding(), (float) source.frustumCullingRatio(),
            source.depthBlocks(), Math.max(0, source.recursionDepth()), source.blackoutPolicy(), source.blackoutState(),
            source.maskAirPolicy(), lighting.ordinal(), source.fidelityFlags(), source.kind(), source.planeOffset(), source.parentPortalKey(),
            source.targetIdentity(), source.nested()));
    }

    public static int packQuarterTurns(int frameQuarterTurns, int mirrorQuarterTurns) {
        return (frameQuarterTurns & 3) | ((mirrorQuarterTurns & 3) << 2);
    }

    public static long[] apertureMask(int width, int height, boolean[] open) {
        long[] mask = new long[(Math.max(0, width * height) + 63) >>> 6];
        for (int bit = 0; bit < open.length; bit++) {
            if (open[bit]) {
                mask[bit >>> 6] |= 1L << (bit & 63);
            }
        }
        return mask;
    }

    public boolean valid() {
        return facing >= 0 && facing < DIRECTIONS.length
            && quarterTurns >= 0 && quarterTurns <= 15
            && apertureWidth >= 1 && apertureHeight >= 1
            && apertureWidth <= MAX_APERTURE_EDGE && apertureHeight <= MAX_APERTURE_EDGE
            && (long) apertureWidth * apertureHeight <= MAX_APERTURE_CELLS
            && apertureMask.length == (((long) apertureWidth * apertureHeight) + 63L) >>> 6
            && openCellCount() > 0
            && depthBlocks >= 0 && depthBlocks <= MAX_DEPTH_BLOCKS
            && recursionDepth >= 0
            && Float.isFinite(nearPlanePadding) && nearPlanePadding >= 0.0F
            && Float.isFinite(aperturePadding) && aperturePadding >= 0.0F
            && Float.isFinite(frustumCullingRatio)
            && blackoutPolicy >= BLACKOUT_OFF && blackoutPolicy <= BLACKOUT_SHELL_AND_BURIED
            && maskAirPolicy >= MASK_AIR_PROJECT && maskAirPolicy <= MASK_AIR_KEEP_REAL
            && lightingPolicy >= 0 && lightingPolicy < LIGHTING_POLICIES.length
            && kind >= 0 && kind <= MAX_KIND
            && Double.isFinite(planeOffset)
            && shape.encodedSize() <= ShapeDescriptor.MAX_BYTES;
    }

    public ApertureDescriptor withParent(int parentKey) {
        return new ApertureDescriptor(originX, originY, originZ, facing, frontSide, quarterTurns, mirror, apertureWidth, apertureHeight,
            apertureMask, shape, nearPlanePadding, aperturePadding, frustumCullingRatio, depthBlocks, recursionDepth, blackoutPolicy,
            blackoutState, maskAirPolicy, lightingPolicy, fidelityFlags, kind, planeOffset, parentKey, targetIdentity, nested);
    }

    public ApertureDescriptor withNested(List<ApertureDescriptor> children) {
        return new ApertureDescriptor(originX, originY, originZ, facing, frontSide, quarterTurns, mirror, apertureWidth, apertureHeight,
            apertureMask, shape, nearPlanePadding, aperturePadding, frustumCullingRatio, depthBlocks, recursionDepth, blackoutPolicy,
            blackoutState, maskAirPolicy, lightingPolicy, fidelityFlags, kind, planeOffset, parentPortalKey, targetIdentity, children);
    }

    public ApertureDescriptor withShape(ShapeDescriptor shape) {
        return new ApertureDescriptor(originX, originY, originZ, facing, frontSide, quarterTurns, mirror, apertureWidth, apertureHeight,
            apertureMask, shape, nearPlanePadding, aperturePadding, frustumCullingRatio, depthBlocks, recursionDepth, blackoutPolicy,
            blackoutState, maskAirPolicy, lightingPolicy, fidelityFlags, kind, planeOffset, parentPortalKey, targetIdentity, nested);
    }

    public boolean apertureOpen(int column, int row) {
        if (column < 0 || row < 0 || column >= apertureWidth || row >= apertureHeight) {
            return false;
        }
        int bit = (row * apertureWidth) + column;
        int word = bit >>> 6;
        return word < apertureMask.length && (apertureMask[word] & (1L << (bit & 63))) != 0L;
    }

    public PlaneShape planeShape() {
        return PlaneShape.fit(shape.shape(), shape.fit(), apertureWidth, apertureHeight, frameOrientation());
    }

    public PlaneTransform frameOrientation() {
        Frame frame = frame();
        int normalAxis = facingDirection().axisIndex();
        int columnAxis = columnAxis(normalAxis);
        int rowAxis = rowAxis(normalAxis);
        Face right = frame.getRight();
        Face up = frame.getUp();
        return new PlaneTransform(right.component(columnAxis), up.component(columnAxis), right.component(rowAxis), up.component(rowAxis),
            0.0D, 0.0D);
    }

    public void cellCoordinates(double x, double y, double z, double[] out2) {
        out2[0] = column(x, y, z);
        out2[1] = row(x, y, z);
    }

    public boolean containsPoint(double x, double y, double z) {
        if (!containsCell((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z))) {
            return false;
        }
        if (shape.isFull()) {
            return true;
        }
        double column = column(x, y, z);
        double row = row(x, y, z);
        PlaneTransform inverse = frameOrientation().inverse();
        double scaleU = Placement.scaleU(shape.fit(), apertureWidth, apertureHeight);
        double scaleV = Placement.scaleV(shape.fit(), apertureWidth, apertureHeight);
        return shape.shape().contains(Placement.unitU(column, row, apertureWidth, apertureHeight, scaleU, scaleV, inverse),
            Placement.unitV(column, row, apertureWidth, apertureHeight, scaleU, scaleV, inverse));
    }

    public boolean containsCell(int x, int y, int z) {
        Face normal = facingDirection();
        if (normal.x() != 0) {
            return x == originX && apertureOpen(z - originZ, y - originY);
        }
        if (normal.y() != 0) {
            return y == originY && apertureOpen(x - originX, z - originZ);
        }
        return z == originZ && apertureOpen(x - originX, y - originY);
    }

    public int openCellCount() {
        int count = 0;
        int cells = apertureWidth * apertureHeight;
        for (int word = 0; word < apertureMask.length; word++) {
            long bits = apertureMask[word];
            int remaining = cells - (word << 6);
            if (remaining <= 0) {
                break;
            }
            if (remaining < 64) {
                bits &= (1L << remaining) - 1L;
            }
            count += Long.bitCount(bits);
        }
        return count;
    }

    public Face facingDirection() {
        return DIRECTIONS[facing];
    }

    public double planeCoordinate() {
        Face normal = facingDirection();
        int origin = normal.x() != 0 ? originX : normal.y() != 0 ? originY : originZ;
        return origin + 0.5D + (normal.x() + normal.y() + normal.z()) * planeOffset;
    }

    /** Center of the aperture plane, including offsets such as a door on a block edge. */
    public Vec3d planeCenter() {
        Frame canonical = Frame.canonical(facingDirection());
        double[] center = {originX, originY, originZ};
        center[canonical.getRight().axisIndex()] += apertureWidth * .5;
        center[canonical.getUp().axisIndex()] += apertureHeight * .5;
        center[facingDirection().axisIndex()] = planeCoordinate();
        return Vec3d.of(center);
    }

    public double signedDistance(double x, double y, double z) {
        Face normal = facingDirection();
        return normal.x() * x + normal.y() * y + normal.z() * z
            - (normal.x() + normal.y() + normal.z()) * planeCoordinate();
    }

    /** Fraction along the segment from the served side, or positive infinity when it misses the opening. */
    public double crossingFraction(Vec3d from, Vec3d to) {
        double side = frontSide ? 1.0D : -1.0D;
        double before = signedDistance(from.x(), from.y(), from.z()) * side;
        double after = signedDistance(to.x(), to.y(), to.z()) * side;
        if (!(before > 0.0D && after <= 0.0D)) {
            return Double.POSITIVE_INFINITY;
        }
        double fraction = before / (before - after);
        Vec3d hit = from.lerp(to, fraction);
        return containsPoint(hit.x(), hit.y(), hit.z()) ? fraction : Double.POSITIVE_INFINITY;
    }

    public int frameQuarterTurns() {
        return quarterTurns & 3;
    }

    public int mirrorQuarterTurns() {
        return (quarterTurns >> 2) & 3;
    }

    public ApertureDescriptor withDepth(int depth) {
        return new ApertureDescriptor(originX, originY, originZ, facing, frontSide, quarterTurns, mirror, apertureWidth,
            apertureHeight, apertureMask, shape, nearPlanePadding, aperturePadding, frustumCullingRatio, depth, recursionDepth,
            blackoutPolicy, blackoutState, maskAirPolicy, lightingPolicy, fidelityFlags, kind, planeOffset, parentPortalKey, targetIdentity,
            nested);
    }

    public Frame frame() {
        Frame frame = Frame.canonical(facingDirection());
        for (int turn = 0; turn < frameQuarterTurns(); turn++) {
            frame = frame.rotateClockwise();
        }
        return frame;
    }

    public OpticTransform mirrorTransform() {
        return OpticTransform.mirror(frame(), apertureArea().center(), QuarterTurn.of(mirrorQuarterTurns()));
    }

    public BlockClaim.LightingPolicy lightingPolicyType() {
        return LIGHTING_POLICIES[lightingPolicy];
    }

    public boolean hasFidelity(int flag) {
        return (fidelityFlags & flag) != 0;
    }

    public Box apertureArea() {
        int[] min = {originX, originY, originZ};
        int[] max = {originX, originY, originZ};
        Frame canonical = Frame.canonical(facingDirection());
        max[canonical.getRight().axisIndex()] += apertureWidth - 1;
        max[canonical.getUp().axisIndex()] += apertureHeight - 1;
        return new Box(min[0], max[0] + BLOCK_EXTENT, min[1], max[1] + BLOCK_EXTENT, min[2], max[2] + BLOCK_EXTENT);
    }

    public ApertureCells aperture() {
        Frame canonical = Frame.canonical(facingDirection());
        int columnAxis = canonical.getRight().axisIndex();
        int rowAxis = canonical.getUp().axisIndex();
        List<Vec3d> cells = new ArrayList<Vec3d>(openCellCount());
        int[] origin = {originX, originY, originZ};
        int[] cell = {originX, originY, originZ};
        for (int row = 0; row < apertureHeight; row++) {
            cell[rowAxis] = origin[rowAxis] + row;
            for (int column = 0; column < apertureWidth; column++) {
                if (!apertureOpen(column, row)) {
                    continue;
                }
                cell[columnAxis] = origin[columnAxis] + column;
                cells.add(new Vec3d(cell[0], cell[1], cell[2]));
            }
        }
        ApertureCells geometry = new ApertureCells();
        geometry.restore(apertureArea(), cells);
        return geometry;
    }

    @Override
    public long[] apertureMask() {
        return apertureMask.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ApertureDescriptor that)) {
            return false;
        }
        return sameSurface(that) && nested.equals(that.nested);
    }

    public boolean sameSurface(ApertureDescriptor that) {
        return sameSurface(that, false, false);
    }

    public boolean sameContentSurface(ApertureDescriptor that) {
        return sameSurface(that, true, false);
    }

    /** The same surface seen to another depth: equal in everything but {@link #depthBlocks()}. */
    public boolean sameSurfaceExceptDepth(ApertureDescriptor that) {
        return sameSurface(that, false, true);
    }

    private boolean sameSurface(ApertureDescriptor that, boolean ignoreSide, boolean ignoreDepth) {
        if (this == that) {
            return true;
        }
        if (that == null) {
            return false;
        }
        return originX == that.originX && originY == that.originY && originZ == that.originZ
            && facing == that.facing && (ignoreSide || frontSide == that.frontSide) && quarterTurns == that.quarterTurns && mirror == that.mirror
            && apertureWidth == that.apertureWidth && apertureHeight == that.apertureHeight
            && Arrays.equals(apertureMask, that.apertureMask)
            && Float.floatToIntBits(nearPlanePadding) == Float.floatToIntBits(that.nearPlanePadding)
            && Float.floatToIntBits(aperturePadding) == Float.floatToIntBits(that.aperturePadding)
            && Float.floatToIntBits(frustumCullingRatio) == Float.floatToIntBits(that.frustumCullingRatio)
            && (ignoreDepth || depthBlocks == that.depthBlocks) && recursionDepth == that.recursionDepth
            && blackoutPolicy == that.blackoutPolicy && blackoutState == that.blackoutState && maskAirPolicy == that.maskAirPolicy
            && lightingPolicy == that.lightingPolicy && fidelityFlags == that.fidelityFlags && kind == that.kind
            && Double.doubleToLongBits(planeOffset) == Double.doubleToLongBits(that.planeOffset)
            && parentPortalKey == that.parentPortalKey && targetIdentity == that.targetIdentity
            && shape.equals(that.shape);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(originX, originY, originZ, facing, frontSide, quarterTurns, mirror, apertureWidth, apertureHeight, shape,
            nearPlanePadding, aperturePadding, frustumCullingRatio, depthBlocks, recursionDepth, blackoutPolicy, blackoutState,
            maskAirPolicy, lightingPolicy, fidelityFlags, kind, planeOffset, parentPortalKey, targetIdentity, nested);
        return result * 31 + Arrays.hashCode(apertureMask);
    }

    @Override
    public String toString() {
        return "ApertureDescriptor[origin=" + originX + "," + originY + "," + originZ
            + ", facing=" + facing + ", frontSide=" + frontSide + ", quarterTurns=" + quarterTurns + ", mirror=" + mirror
            + ", aperture=" + apertureWidth + "x" + apertureHeight + ", mask=" + Arrays.toString(apertureMask) + ", shape=" + shape.format()
            + ", nearPlanePadding=" + nearPlanePadding + ", aperturePadding=" + aperturePadding
            + ", frustumCullingRatio=" + frustumCullingRatio + ", depthBlocks=" + depthBlocks + ", recursionDepth=" + recursionDepth
            + ", blackoutPolicy=" + blackoutPolicy + ", blackoutState=" + blackoutState + ", maskAirPolicy=" + maskAirPolicy
            + ", lightingPolicy=" + lightingPolicy + ", fidelityFlags=" + fidelityFlags + ", kind=" + kind
            + ", planeOffset=" + planeOffset + ", parentPortalKey=" + parentPortalKey + ", targetIdentity=" + targetIdentity + ", nested=" + nested + "]";
    }

    private double column(double x, double y, double z) {
        return switch (facingDirection().axisIndex()) {
            case 0 -> z - originZ;
            default -> x - originX;
        };
    }

    private double row(double x, double y, double z) {
        return switch (facingDirection().axisIndex()) {
            case 1 -> z - originZ;
            default -> y - originY;
        };
    }

    private static int columnAxis(int normalAxis) {
        return normalAxis == 0 ? 2 : 0;
    }

    private static int rowAxis(int normalAxis) {
        return normalAxis == 1 ? 2 : 1;
    }

    private static int quarterTurnsFrom(Frame canonical, Frame frame) {
        Frame candidate = canonical;
        for (int turn = 0; turn < 4; turn++) {
            if (candidate.getNormal() == frame.getNormal() && candidate.getRight() == frame.getRight()
                && candidate.getUp() == frame.getUp()) {
                return turn;
            }
            candidate = candidate.rotateClockwise();
        }
        return -1;
    }

    public record Source(CellAperture aperture,
                         Frame frame,
                         boolean frontSide,
                         boolean mirror,
                         int mirrorQuarterTurns,
                         double nearPlanePadding,
                         double aperturePadding,
                         double frustumCullingRatio,
                         int depthBlocks,
                         int recursionDepth,
                         int blackoutPolicy,
                         int blackoutState,
                         int maskAirPolicy,
                         BlockClaim.LightingPolicy lightingPolicy,
                         int fidelityFlags,
                         int kind,
                         double planeOffset,
                         int parentPortalKey,
                         long targetIdentity,
                         ShapeDescriptor shape,
                         List<ApertureDescriptor> nested) {
    }
}
