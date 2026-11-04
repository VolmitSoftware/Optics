package art.arcane.optics.render;

/**
 * How renderer facts are gathered: whether a class that only one renderer ships is on the class path, and the name of
 * the active GPU device backend. The host implements this against its own class loader and graphics device; Optics
 * never touches either itself.
 */
public interface RenderProbe {
    /** True when a class resource such as {@code net/irisshaders/iris/Iris.class} is loadable. */
    boolean classPresent(String resourcePath);

    /** The active device backend name ({@code "OpenGL"}, {@code "Vulkan"}, {@code "Metal"}), or empty before a device exists. */
    String deviceName();
}
