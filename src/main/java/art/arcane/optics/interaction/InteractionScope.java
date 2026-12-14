package art.arcane.optics.interaction;

import java.util.Objects;

/** A host binds its adapter for the duration of a callback. Nested bindings unwind even on failure. */
public final class InteractionScope<A, C> {
    private record Binding<A, C>(A actor, C context) {}
    private final ThreadLocal<Binding<A, C>> binding = new ThreadLocal<>();

    public void run(A actor, C context, Runnable callback) {
        var outer = binding.get();
        binding.set(new Binding<>(Objects.requireNonNull(actor), Objects.requireNonNull(context)));
        try {
            callback.run();
        } finally {
            if (outer == null) {
                binding.remove();
            } else {
                binding.set(outer);
            }
        }
    }

    public C current(Object actor) {
        var active = binding.get();
        return active != null && active.actor == actor ? active.context : null;
    }
}
