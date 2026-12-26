package art.arcane.optics.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.function.BiFunction;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

final class SharedRuntimeTest {
    private static final String SERVICE = "gravity";

    @BeforeEach
    @AfterEach
    void clearTable() {
        System.getProperties().remove(SharedRuntime.PROPERTY);
    }

    @Test
    void aLoneCopyOwns() {
        Map<String, Object> wormholes = register("0.2.0", 1, "wormholes");

        assertTrue(SharedRuntime.owns(SERVICE, wormholes));
    }

    @Test
    void noCandidatesMeansNoOwner() {
        assertNull(SharedRuntime.owner(SERVICE));
    }

    @Test
    void newerAdaptCopyOwnsOverOlderWormholes() {
        Map<String, Object> wormholes = register("0.2.0", 1, "wormholes");
        Map<String, Object> adapt = register("0.3.0", 2, "adapt");

        assertTrue(SharedRuntime.owns(SERVICE, adapt));
        assertFalse(SharedRuntime.owns(SERVICE, wormholes));
    }

    @Test
    void newerWormholesCopyOwnsOverOlderAdapt() {
        Map<String, Object> adapt = register("0.2.0", 1, "adapt");
        Map<String, Object> wormholes = register("0.10.0", 1, "wormholes");

        assertTrue(SharedRuntime.owns(SERVICE, wormholes));
        assertFalse(SharedRuntime.owns(SERVICE, adapt));
    }

    @Test
    void equalVersionsGoToTheHigherProtocolThenTheFirstEmbedderId() {
        Map<String, Object> wormholes = register("0.2.0", 2, "wormholes");
        Map<String, Object> adapt = register("0.2.0", 1, "adapt");
        assertTrue(SharedRuntime.owns(SERVICE, wormholes));

        clearTable();
        Map<String, Object> tiedWormholes = register("0.2.0", 1, "wormholes");
        Map<String, Object> tiedAdapt = register("0.2.0", 1, "adapt");
        assertTrue(SharedRuntime.owns(SERVICE, tiedAdapt));
        assertFalse(SharedRuntime.owns(SERVICE, tiedWormholes));
        assertFalse(SharedRuntime.owns(SERVICE, adapt));
    }

    @Test
    void electionIsTheSameWhateverTheRegistrationOrder() {
        register("0.2.0", 1, "wormholes");
        register("0.2.1", 1, "adapt");
        Object first = SharedRuntime.owner(SERVICE).get(SharedRuntime.EMBEDDER);
        clearTable();
        register("0.2.1", 1, "adapt");
        register("0.2.0", 1, "wormholes");

        assertEquals(first, SharedRuntime.owner(SERVICE).get(SharedRuntime.EMBEDDER));
    }

    @Test
    void aCopyRegisteringAfterTheSealIsACaller() {
        Map<String, Object> wormholes = register("0.2.0", 1, "wormholes");
        assertTrue(SharedRuntime.owns(SERVICE, wormholes));

        Map<String, Object> late = register("9.0.0", 9, "adapt");

        assertFalse(SharedRuntime.owns(SERVICE, late));
        assertSame(wormholes, SharedRuntime.owner(SERVICE));
    }

    @Test
    void callersReachTheOwnerHandleWithPlainValues() {
        BiFunction<String, Object[], Object> owner = (operation, arguments) -> operation + ":" + arguments[0];
        SharedRuntime.register(SERVICE, "0.2.0", 1, "wormholes", Map.of("call", owner));
        register("0.1.0", 1, "adapt");

        @SuppressWarnings("unchecked")
        BiFunction<String, Object[], Object> handle = (BiFunction<String, Object[], Object>)
            ((Map<String, Object>) SharedRuntime.owner(SERVICE).get(SharedRuntime.HANDLES)).get("call");

        assertEquals("frame:1", handle.apply("frame", new Object[]{1}));
    }

    @Test
    void servicesElectIndependently() {
        register("0.2.0", 1, "wormholes");
        Map<String, Object> other = SharedRuntime.register("light", "0.1.0", 1, "adapt", Map.of());

        assertTrue(SharedRuntime.owns("light", other));
        assertEquals(1, SharedRuntime.candidates("light").size());
    }

    @Test
    void versionsCompareNumerically() {
        assertTrue(SharedRuntime.compareVersions("0.10.0", "0.9.9") > 0);
        assertTrue(SharedRuntime.compareVersions("1.0", "1.0.1") < 0);
        assertEquals(0, SharedRuntime.compareVersions("1.0", "1.0.0"));
        assertTrue(SharedRuntime.compareVersions("1.0.0", "1.0.0-beta") > 0);
        assertTrue(SharedRuntime.compareVersions("1.0.0.0", "0.2.1") > 0);
        assertTrue(SharedRuntime.compareVersions("1.0.0.10", "1.0.0.9") > 0);
        assertTrue(SharedRuntime.compareVersions("1.0.1.0", "1.0.0.99") > 0);
    }

    @Test
    void runtimeVersionMatchesTheBuild() throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(Path.of("gradle.properties"))) {
            properties.load(input);
        }

        assertEquals(properties.getProperty("opticsVersion"), SharedRuntime.VERSION);
    }

    private static Map<String, Object> register(String version, int protocol, String embedder) {
        return SharedRuntime.register(SERVICE, version, protocol, embedder, Map.of());
    }
}
