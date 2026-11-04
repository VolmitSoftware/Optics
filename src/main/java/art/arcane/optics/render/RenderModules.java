package art.arcane.optics.render;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The renderer modules a host knows about, in priority order. Registration order decides ownership: for each
 * {@link RenderRole} the first registered module that is present owns the role, so hosts register the renderers that
 * take over the frame (Sodium, Metal shaders) before the ones they replace (vanilla).
 */
public final class RenderModules {
    private final Map<String, RenderModule> modules = new LinkedHashMap<String, RenderModule>();

    public RenderModules register(RenderModule module) {
        Objects.requireNonNull(module, "module");
        if (modules.putIfAbsent(module.id(), module) != null) {
            throw new IllegalArgumentException("render module " + module.id() + " is already registered");
        }
        return this;
    }

    public List<RenderModule> registered() {
        return List.copyOf(modules.values());
    }

    /** Asks the probe which modules are present and which device is active, and fixes the answer into an environment. */
    public RenderEnvironment resolve(RenderProbe probe) {
        Objects.requireNonNull(probe, "probe");
        List<RenderModule> present = new ArrayList<RenderModule>();
        Map<RenderRole, RenderModule> owners = new EnumMap<RenderRole, RenderModule>(RenderRole.class);
        for (RenderModule module : modules.values()) {
            if (!module.present(probe)) {
                continue;
            }
            present.add(module);
            for (RenderRole role : module.roles()) {
                owners.putIfAbsent(role, module);
            }
        }
        return new RenderEnvironment(RenderDevice.named(probe.deviceName()), present, owners);
    }
}
