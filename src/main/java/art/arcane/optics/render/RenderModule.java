package art.arcane.optics.render;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A renderer the client may be running: a mod such as Sodium or Iris, or the vanilla pipeline itself. A module is
 * present when its marker class is loadable (a builtin is always present), performs zero or more {@link RenderRole}s,
 * and says whether the terrain it draws honours a clip plane.
 *
 * @param id           a short lower-case identifier unique within a {@link RenderModules} registry
 * @param marker       the class resource that proves the module is installed, or empty for a builtin
 * @param clipsTerrain whether this module's terrain pass respects the host's clip plane; only a TERRAIN owner may claim it
 * @param roles        the roles this module performs when present
 */
public record RenderModule(String id, String marker, boolean clipsTerrain, Set<RenderRole> roles) {
    public RenderModule {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(marker, "marker");
        Objects.requireNonNull(roles, "roles");
        if (id.isBlank()) {
            throw new IllegalArgumentException("render module id must not be blank");
        }
        roles = Set.copyOf(roles);
        if (clipsTerrain && !roles.contains(RenderRole.TERRAIN)) {
            throw new IllegalArgumentException("render module " + id + " claims to clip terrain without owning it");
        }
    }

    /** A module proven present by a marker class. */
    public static RenderModule of(String id, String marker, boolean clipsTerrain, RenderRole... roles) {
        Objects.requireNonNull(marker, "marker");
        if (marker.isBlank()) {
            throw new IllegalArgumentException("render module " + id + " needs a marker class; use builtin() for one that is always present");
        }
        return new RenderModule(id, marker, clipsTerrain, Set.copyOf(List.of(roles)));
    }

    /** A module that is always present, such as the vanilla renderer. */
    public static RenderModule builtin(String id, boolean clipsTerrain, RenderRole... roles) {
        return new RenderModule(id, "", clipsTerrain, Set.copyOf(List.of(roles)));
    }

    public boolean builtin() {
        return marker.isEmpty();
    }

    public boolean performs(RenderRole role) {
        return roles.contains(role);
    }

    /** Whether this module is installed on the client the probe describes. */
    public boolean present(RenderProbe probe) {
        return builtin() || probe.classPresent(marker);
    }
}
