package art.arcane.optics.fidelity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

final class BlockEntityMaterialsTest {
    @Test
    void endGatewayMaterialMapsToItsSampledType() {
        assertEquals("minecraft:end_gateway", BlockEntityMaterials.typeKey("END_GATEWAY"));
        assertTrue(BlockEntityMaterials.allowed("minecraft:end_gateway", List.of("minecraft:end_gateway"), false));
    }
}
