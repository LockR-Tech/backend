package com.huynqb.laundrylocker.order.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.huynqb.laundrylocker.order.dto.AcceptDroneOrderRequest;
import com.huynqb.laundrylocker.order.dto.ConfirmDroneLoadingRequest;
import com.huynqb.laundrylocker.order.service.DroneFlightLogService;
import com.huynqb.laundrylocker.order.service.DroneFlightLogStorage;
import com.huynqb.laundrylocker.order.service.DroneOrderMaintenanceService;
import com.huynqb.laundrylocker.order.service.DroneTelemetrySigner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockPart;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/// F1-G29 — hộp đen chuyến bay trên Postgres THẬT (Flyway V48) qua đúng controller Pi gọi: chữ ký HMAC của drone,
/// băm từng file, gửi lại idempotent, gắn với nhiệm vụ đang bay, và các API admin đọc lại đúng dữ liệu đã lưu.
class DroneFlightLogPostgresTest extends DroneFlowPostgresTestBase {

    private static final String SECRET = "lockr-test-secret";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private DroneFlightLogService service;
    @Autowired
    private DroneFlightLogStorage storage;
    @Autowired
    private DroneOrderMaintenanceService maintenanceService;
    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mvc;
    private Path storageRoot;
    private Object originalRoot;
    private Object originalSecret;

    @BeforeEach
    void setUp() throws IOException {
        jdbc.execute("TRUNCATE order_schema.drone_flight_log_events, order_schema.drone_flight_logs RESTART IDENTITY");
        storageRoot = Files.createTempDirectory("flight-logs");
        originalRoot = ReflectionTestUtils.getField(storage, "root");
        originalSecret = ReflectionTestUtils.getField(service, "secret");
        ReflectionTestUtils.setField(storage, "root", storageRoot);
        ReflectionTestUtils.setField(service, "secret", SECRET);
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    void tearDown() throws IOException {
        ReflectionTestUtils.setField(storage, "root", originalRoot);
        ReflectionTestUtils.setField(service, "secret", originalSecret);
        try (Stream<Path> walk = Files.walk(storageRoot)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    @Test
    void signedUploadIsStoredOnceAndReadBackByAdmin() throws Exception {
        Instant armed = Instant.now().minus(10, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS);
        Upload upload = new Upload("DRONE-S550-07", "20261215T010203Z-abc123", null, armed);

        JsonNode created = json(send(upload).andExpect(status().isCreated()).andReturn());
        long id = created.at("/data/id").asLong();
        assertEquals("NONE", created.at("/data/missionLink").asText(), "no mission of this drone ⇒ unlinked");
        assertFalse(created.at("/data/duplicate").asBoolean());

        // Pi gửi lại cùng phiên (mất phản hồi lần trước) ⇒ trả lại bản đã lưu, không tạo bản thứ hai.
        JsonNode again = json(send(upload.resigned()).andExpect(status().isOk()).andReturn());
        assertTrue(again.at("/data/duplicate").asBoolean());
        assertEquals(id, again.at("/data/id").asLong());
        assertEquals(1, count("drone_flight_logs"));

        // File nằm đúng chỗ, đúng byte Pi gửi.
        Path dir = storageRoot.resolve("DRONE-S550-07").resolve("20261215T010203Z-abc123");
        assertArrayEquals(upload.tlogGz, Files.readAllBytes(dir.resolve(DroneFlightLogStorage.TLOG)));
        assertTrue(Files.isRegularFile(dir.resolve(DroneFlightLogStorage.EVENTS)));
        assertFalse(Files.exists(storageRoot.resolve(".incoming")) && Files.list(storageRoot.resolve(".incoming")).findAny().isPresent(),
                "no staging leftovers");

        // Đếm sự kiện từ chính file (dòng hỏng bị bỏ), không tin số trong manifest.
        assertEquals(4, count("drone_flight_log_events"));
        Map<String, Object> row = jdbc.queryForMap(
                "select event_count, warning_count, critical_count, distance_m, modes, tlog_sha256 "
                        + "from order_schema.drone_flight_logs where id = ?", id);
        assertEquals(4, row.get("event_count"));
        assertEquals(1, row.get("warning_count"));
        assertEquals(1, row.get("critical_count"));
        assertEquals(812.5, (Double) row.get("distance_m"), 0.001);
        assertEquals("GUIDED,AUTO,LAND", row.get("modes"));
        assertEquals(sha256(upload.tlogGz), row.get("tlog_sha256"));

        JsonNode list = json(mvc.perform(get("/api/admin/drone-flight-logs").param("droneCode", "drone-s550-07"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(1, list.at("/data/totalElements").asInt());
        assertEquals(List.of("GUIDED", "AUTO", "LAND"),
                objectMapper.convertValue(list.at("/data/content/0/modes"), List.class));
        assertEquals(0, json(mvc.perform(get("/api/admin/drone-flight-logs").param("severity", "CRITICAL")
                .param("droneCode", "OTHER")).andReturn()).at("/data/totalElements").asInt());

        JsonNode stats = json(mvc.perform(get("/api/admin/drone-flight-logs/stats")).andReturn());
        assertEquals(1, stats.at("/data/flights").asInt());
        assertEquals(1, stats.at("/data/withWarnings").asInt());
        assertEquals(1, stats.at("/data/withCritical").asInt());
        assertEquals(1, stats.at("/data/unlinked").asInt());
        // Bấm thẻ "có cảnh báo" ra đúng số chuyến của thẻ.
        assertEquals(stats.at("/data/withWarnings").asInt(), json(mvc.perform(get("/api/admin/drone-flight-logs")
                .param("severity", "WARNING")).andReturn()).at("/data/totalElements").asInt());

        JsonNode detail = json(mvc.perform(get("/api/admin/drone-flight-logs/" + id)).andExpect(status().isOk()).andReturn());
        JsonNode events = detail.at("/data/events");
        assertEquals(4, events.size());
        assertEquals("ARMED", events.get(0).get("type").asText());
        assertEquals("CRITICAL", events.get(2).get("severity").asText());
        assertEquals(30, events.get(1).at("/data/threshold").asInt(), "event data is returned as JSON");

        JsonNode track = json(mvc.perform(get("/api/admin/drone-flight-logs/" + id + "/track")).andReturn());
        assertEquals(3, track.at("/data").size());
        assertEquals(10.8412345, track.at("/data/0/lat").asDouble(), 1e-9);

        MvcResult download = mvc.perform(get("/api/admin/drone-flight-logs/" + id + "/files/tlog"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted()).andReturn();
        MvcResult file = mvc.perform(asyncDispatch(download)).andExpect(status().isOk()).andReturn();
        assertArrayEquals(upload.tlogRaw, file.getResponse().getContentAsByteArray(), "download is the original .tlog");
        assertTrue(file.getResponse().getHeader("Content-Disposition").contains("DRONE-S550-07_20261215T010203Z-abc123.tlog"));
    }

    @Test
    void forgedOrTamperedUploadsAreRejectedWithoutLeavingFiles() throws Exception {
        Instant armed = Instant.now().minus(5, ChronoUnit.MINUTES);
        Upload upload = new Upload("DRONE-S550-07", "20261215T020000Z-def456", null, armed);

        send(upload.withSignature("00".repeat(32))).andExpect(status().isUnauthorized());
        // Khoá của drone khác (lộ khoá một Pi không giả được drone khác).
        send(upload.signedAs("DRONE-OTHER")).andExpect(status().isUnauthorized());
        // File bị sửa sau khi ký ⇒ băm không khớp manifest.
        send(upload.withTamperedTlog()).andExpect(status().isUnprocessableEntity());
        // Bản ghi lại cũ (signedAt quá 10 phút) ⇒ từ chối.
        send(upload.signedAt(Instant.now().minus(20, ChronoUnit.MINUTES))).andExpect(status().isUnauthorized());

        assertEquals(0, count("drone_flight_logs"));
        try (Stream<Path> files = Files.walk(storageRoot)) {
            assertTrue(files.noneMatch(Files::isRegularFile), "rejected uploads leave no files");
        }
    }

    @Test
    void flightIsLinkedToTheMissionTheDroneWasLaunchedFor() throws Exception {
        bothTechniciansOnDuty();
        long orderId = bookedAndPickedUpBy(TECH_NEAR);
        maintenanceService.accept(orderId, TECH_NEAR, "acc-" + orderId, new AcceptDroneOrderRequest(DRONE_A1));
        maintenanceService.confirmLoading(orderId, TECH_NEAR, "load-1",
                new ConfirmDroneLoadingRequest(1200, null, true, true, true, null));
        maintenanceService.launch(orderId, TECH_NEAR, "launch-1");
        long missionId = missionRepository.findByOrderId(orderId).orElseThrow().getId();
        Instant armed = Instant.now().plus(1, ChronoUnit.MINUTES);

        // Pi không biết nhiệm vụ (mất MQTT lúc nhận mục tiêu) ⇒ máy chủ khớp theo drone + giờ phóng.
        JsonNode matched = json(send(new Upload("DRONE-A1", "20261215T030000Z-aaa111", null, armed))
                .andExpect(status().isCreated()).andReturn());
        assertEquals("MATCHED", matched.at("/data/missionLink").asText());
        assertEquals(orderId, matched.at("/data/orderId").asLong());
        assertEquals(missionId, matched.at("/data/missionId").asLong());

        // Pi báo đúng nhiệm vụ của nó ⇒ REPORTED.
        JsonNode reported = json(send(new Upload("DRONE-A1", "20261215T030500Z-bbb222", missionId, armed))
                .andExpect(status().isCreated()).andReturn());
        assertEquals("REPORTED", reported.at("/data/missionLink").asText());

        // Drone khác cùng giờ: không được gắn vào đơn của DRONE-A1, kể cả khi báo missionId của nó.
        JsonNode other = json(send(new Upload("DRONE-A2", "20261215T031000Z-ccc333", missionId, armed))
                .andExpect(status().isCreated()).andReturn());
        assertEquals("NONE", other.at("/data/missionLink").asText());

        JsonNode forOrder = json(mvc.perform(get("/api/admin/drone-flight-logs/orders/" + orderId)).andReturn());
        assertEquals(2, forOrder.at("/data").size());
        assertEquals(2, json(mvc.perform(get("/api/admin/drone-flight-logs").param("link", "LINKED")).andReturn())
                .at("/data/totalElements").asInt());
        assertEquals(1, json(mvc.perform(get("/api/admin/drone-flight-logs").param("link", "UNLINKED")).andReturn())
                .at("/data/totalElements").asInt());
    }

    // ------------------------------------------------------------------ dựng bản tải lên như Pi

    private org.springframework.test.web.servlet.ResultActions send(Upload u) throws Exception {
        return mvc.perform(multipart("/api/drone-flight-logs")
                .file(new MockMultipartFile("tlog", "flight.tlog.gz", "application/gzip", u.tlogGz))
                .file(new MockMultipartFile("events", "events.jsonl.gz", "application/gzip", u.eventsGz))
                .file(new MockMultipartFile("track", "track.jsonl.gz", "application/gzip", u.trackGz))
                .part(new MockPart("manifest", u.manifestJson.getBytes(StandardCharsets.UTF_8)))
                .header("X-Drone-Id", u.drone)
                .header("X-Drone-Signature", u.signature));
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from order_schema." + table, Integer.class);
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(data);
        }
        return out.toByteArray();
    }

    private final class Upload {
        final String drone;
        final String session;
        final Long missionId;
        final Instant armed;
        byte[] tlogRaw;
        byte[] tlogGz;
        byte[] eventsGz;
        byte[] trackGz;
        Instant signedAt = Instant.now();
        String manifestJson;
        String signature;

        Upload(String drone, String session, Long missionId, Instant armed) throws Exception {
            this.drone = drone;
            this.session = session;
            this.missionId = missionId;
            this.armed = armed;
            tlogRaw = new byte[6000];
            new Random(42).nextBytes(tlogRaw);
            tlogGz = gzip(tlogRaw);
            double t = armed.toEpochMilli() / 1000.0;
            String events = String.join("\n",
                    "{\"t\":" + t + ",\"type\":\"ARMED\",\"severity\":\"INFO\",\"message\":\"Drone arm (chế độ GUIDED)\"}",
                    "{\"t\":" + (t + 60) + ",\"type\":\"BATTERY_LOW\",\"severity\":\"WARNING\",\"message\":\"Pin còn 28%\","
                            + "\"data\":{\"percent\":28,\"threshold\":30}}",
                    "not json",
                    "{\"t\":" + (t + 90) + ",\"type\":\"ATTITUDE_EXTREME\",\"severity\":\"CRITICAL\",\"message\":\"Drone nghiêng 75°\"}",
                    "{\"t\":" + (t + 120) + ",\"type\":\"DISARMED\",\"severity\":\"INFO\"}") + "\n";
            eventsGz = gzip(events.getBytes(StandardCharsets.UTF_8));
            String track = String.join("\n",
                    "{\"t\":" + t + ",\"lat\":10.8412345,\"lng\":106.8098765,\"altM\":0.0,\"battery\":80,\"mode\":\"GUIDED\"}",
                    "{\"t\":" + (t + 1) + ",\"lat\":10.8413,\"lng\":106.8099,\"altM\":12.5,\"speedMs\":6.2,\"battery\":79,\"mode\":\"AUTO\"}",
                    "{\"t\":" + (t + 2) + ",\"lat\":10.8414,\"lng\":106.8100,\"altM\":25.0,\"speedMs\":8.0,\"battery\":78,\"mode\":\"AUTO\"}") + "\n";
            trackGz = gzip(track.getBytes(StandardCharsets.UTF_8));
            sign(drone);
        }

        void sign(String signingDrone) throws Exception {
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("durationS", 120.0);
            summary.put("airborneS", 110.0);
            summary.put("distanceM", 812.5);
            summary.put("maxRelativeAltM", 25.0);
            summary.put("maxGroundSpeedMs", 8.0);
            summary.put("batteryStartPercent", 80);
            summary.put("batteryMinPercent", 28);
            summary.put("modes", List.of("GUIDED", "AUTO", "LAND"));
            summary.put("messageCount", 1234);
            summary.put("trackPoints", 3);
            summary.put("eventCount", 99);   // số sai: máy chủ phải đếm từ file
            Map<String, Object> files = new LinkedHashMap<>();
            files.put("tlog", Map.of("name", "flight.tlog.gz", "sha256", sha256(tlogGz), "bytes", tlogGz.length,
                    "rawBytes", tlogRaw.length));
            files.put("events", Map.of("name", "events.jsonl.gz", "sha256", sha256(eventsGz), "bytes", eventsGz.length));
            files.put("track", Map.of("name", "track.jsonl.gz", "sha256", sha256(trackGz), "bytes", trackGz.length));
            Map<String, Object> manifest = new LinkedHashMap<>();
            manifest.put("schemaVersion", 1);
            manifest.put("recorderVersion", 1);
            manifest.put("droneId", drone);
            manifest.put("sessionId", session);
            manifest.put("startedAt", armed.minusSeconds(30).toString());
            manifest.put("armedAt", armed.toString());
            manifest.put("disarmedAt", armed.plusSeconds(120).toString());
            manifest.put("endedAt", armed.plusSeconds(130).toString());
            manifest.put("endReason", "DISARMED");
            manifest.put("missionId", missionId);
            manifest.put("summary", summary);
            manifest.put("files", files);
            manifest.put("signedAt", signedAt.toString());
            manifestJson = objectMapper.writeValueAsString(manifest);
            signature = DroneTelemetrySigner.sign(DroneTelemetrySigner.deviceKey(SECRET, signingDrone),
                    DroneFlightLogService.signingTopic(drone), manifestJson);
        }

        Upload resigned() throws Exception {
            signedAt = Instant.now();
            sign(drone);
            return this;
        }

        Upload withSignature(String forged) {
            signature = forged;
            return this;
        }

        Upload signedAs(String otherDrone) throws Exception {
            sign(otherDrone);
            return this;
        }

        Upload withTamperedTlog() throws Exception {
            sign(drone);
            byte[] copy = tlogGz.clone();
            copy[copy.length / 2] ^= 0x5A;
            tlogGz = copy;
            return this;
        }

        Upload signedAt(Instant at) throws Exception {
            tlogGz = gzip(tlogRaw);
            signedAt = at;
            sign(drone);
            return this;
        }
    }
}
