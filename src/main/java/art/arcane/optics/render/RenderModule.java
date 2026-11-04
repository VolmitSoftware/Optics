package art.arcane.optics.render;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A renderer the client may be running: a mod such as Sodium or Iris, or the vanilla pipeline itself. A module is
 * present when its marker class is loadable (a builtin is always present), performs zero or more {@link RenderRole}s,
 * says whether the terrain it draws honours a clip plane, and whether that terrain may run in more than one world
 * renderer at a time.
 *
 * @param id           a short lower-case identifier unique within a {@link RenderModules} registry
 * @param marker       the class resource that proves the module is installed, or empty for a builtin
 * @param clipsTerrain whether this module's terrain pass respects the host's clip plane; only a TERRAIN owner may claim it
 * @param sharedTerrain whether this module keeps one terrain store for the whole client, so the host must drive its terrain
 *                      through a single world renderer; only a TERRAIN owner may claim it
 * @param roles        the roles this module performs when present
 */
public record RenderModule(String id, String marker, boolean clipsTerrain, boolean sharedTerrain, Set<RenderRole> roles) {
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
        if (sharedTerrain && !roles.contains(RenderRole.TERRAIN)) {
            throw new IllegalArgumentException("render module " + id + " claims a shared terrain store without owning terrain");
        }
    }

    /** A module proven present by a marker class. */
    public static RenderModule of(String id, String marker, boolean clipsTerrain, RenderRole... roles) {
        Objects.requireNonNull(marker, "marker");
        if (marker.isBlank()) {
            throw new IllegalArgumentException("render module " + id + " needs a marker class; use builtin() for one that is always present");
        }
        return new RenderModule(id, marker, clipsTerrain, false, Set.copyOf(List.of(roles)));
    }

    /** A module that is always present, such as the vanilla renderer. */
    public static RenderModule builtin(String id, boolean clipsTerrain, RenderRole... roles) {
        return new RenderModule(id, "", clipsTerrain, false, Set.copyOf(List.of(roles)));
    }

    /** This module with one terrain store for the whole client. */
    public RenderModule withSharedTerrain() {
        return new RenderModule(id, marker, clipsTerrain, true, roles);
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
