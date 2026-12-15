package com.huynqb.laundrylocker.order.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// F1-G29 — vector kiểm chéo với Pi: `iot/drone-iot/tests/test_blackbox.py::SignatureVectorTest` phải ra đúng các số
/// này. Đổi công thức ký hộp đen ⇒ sửa cả hai phía.
class DroneFlightLogSignatureTest {

    private static final String SECRET = "lockr-test-secret";
    private static final String DRONE = "DRONE-S550-07";
    private static final String MANIFEST = "{\"droneId\":\"DRONE-S550-07\",\"sessionId\":\"20261215T010203Z-abc123\"}";

    @Test
    void matchesThePiSignature() {
        String deviceKey = DroneTelemetrySigner.deviceKey(SECRET, DRONE);
        assertEquals("caf9111059ad56639aab7006b9e301ee941bb61d7a1fdc6764adeb4a8409a43d", deviceKey);
        assertEquals("lockr/drones/DRONE-S550-07/flight-log", DroneFlightLogService.signingTopic(DRONE));
        String signature = DroneTelemetrySigner.sign(deviceKey, DroneFlightLogService.signingTopic(DRONE), MANIFEST);
        assertEquals("d320a51ee34d5f5852c99c7f036acdcbde5fca30ef45b364bebe291de6ea02ec", signature);
        assertTrue(DroneTelemetrySigner.verify(SECRET, DRONE, DroneFlightLogService.signingTopic(DRONE), MANIFEST,
                signature.toUpperCase()));
        assertFalse(DroneTelemetrySigner.verify(SECRET, "DRONE-OTHER", DroneFlightLogService.signingTopic(DRONE),
                MANIFEST, signature));
    }

    @Test
    void storageRejectsPathTricks() {
        assertTrue(DroneFlightLogStorage.validSessionId("20261215T010203Z-abc123"));
        assertFalse(DroneFlightLogStorage.validSessionId("../../etc"));
        assertFalse(DroneFlightLogStorage.validSessionId("a/b"));
        assertFalse(DroneFlightLogStorage.validSessionId(".hidden"));
        assertFalse(DroneFlightLogStorage.validDroneCode("DRONE/1"));
        assertTrue(DroneFlightLogStorage.validDroneCode("DRONE-S550-07"));
    }
}
