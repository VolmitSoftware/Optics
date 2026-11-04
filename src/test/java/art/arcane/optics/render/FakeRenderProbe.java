package art.arcane.optics.render;

import java.util.HashSet;
import java.util.Set;

public final class FakeRenderProbe implements RenderProbe {
    private final Set<String> classes = new HashSet<String>();
    private String deviceName = "";

    public FakeRenderProbe with(String... resourcePaths) {
        for (String resourcePath : resourcePaths) {
            classes.add(resourcePath);
        }
        return this;
    }

    public FakeRenderProbe device(String name) {
        this.deviceName = name;
        return this;
    }

    @Override
    public boolean classPresent(String resourcePath) {
        return classes.contains(resourcePath);
    }

    @Override
    public String deviceName() {
        return deviceName;
    }
}
