package art.arcane.optics.render;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A snapshot of the client's renderer: the active device, every module that is present, and which module owns each
 * role. Immutable; {@link #withDevice(RenderDevice)} produces a new snapshot once the device becomes known.
 */
public final class RenderEnvironment {
    private final RenderDevice device;
    private final List<RenderModule> present;
    private final Map<RenderRole, RenderModule> owners;

    public RenderEnvironment(RenderDevice device, List<RenderModule> present, Map<RenderRole, RenderModule> owners) {
        this.device = Objects.requireNonNull(device, "device");
        this.present = List.copyOf(Objects.requireNonNull(present, "present"));
        Map<RenderRole, RenderModule> copy = new EnumMap<RenderRole, RenderModule>(RenderRole.class);
        copy.putAll(Objects.requireNonNull(owners, "owners"));
        this.owners = Collections.unmodifiableMap(copy);
    }

    public RenderDevice device() {
        return device;
    }

    /** Present modules in registration order. */
    public List<RenderModule> present() {
        return present;
    }

    /** The module owning each role that any present module performs. */
    public Map<RenderRole, RenderModule> owners() {
        return owners;
    }

    public Optional<RenderModule> owner(RenderRole role) {
        return Optional.ofNullable(owners.get(role));
    }

    public boolean installed(String moduleId) {
        for (RenderModule module : present) {
            if (module.id().equals(moduleId)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the terrain owner honours the host's clip plane; false when nothing owns terrain. */
    public boolean clipsTerrain() {
        RenderModule terrain = owners.get(RenderRole.TERRAIN);
        return terrain != null && terrain.clipsTerrain();
    }

    /** Whether the host may give each world its own renderer; false when the terrain owner keeps one store for the client. */
    public boolean worldRendererPerLevel() {
        RenderModule terrain = owners.get(RenderRole.TERRAIN);
        return terrain == null || !terrain.sharedTerrain();
    }

    public RenderEnvironment withDevice(RenderDevice device) {
        return new RenderEnvironment(device, present, owners);
    }

    /** {@code device/terrain-owner/shading-owner}, with {@code none} for an unowned role. */
    public String describe() {
        return device.key() + "/" + ownerId(RenderRole.TERRAIN) + "/" + ownerId(RenderRole.SHADING);
    }

    private String ownerId(RenderRole role) {
        RenderModule owner = owners.get(role);
        return owner == null ? "none" : owner.id();
    }

    @Override
    public String toString() {
        return describe();
    }
}
