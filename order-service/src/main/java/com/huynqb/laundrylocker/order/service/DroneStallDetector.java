package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneFlightTrackPoint;
import com.huynqb.laundrylocker.order.model.DroneIncidentStates;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneFlightTrackPointRepository;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * F1-G30 — drone dừng bất thường giữa chuyến. Mỗi 30 giây xét các chuyến đang bay của drone có gửi telemetry
 * (điểm đo thật đã lưu ở {@code drone_flight_track_points}, nên khởi động lại service vẫn tính tiếp):
 * <ul>
 *   <li>các điểm đo gần nhất cùng nằm trong {@value #STATIONARY_RADIUS_M} m quanh điểm mới nhất và kéo dài từ
 *   {@code drone-stall-minutes} (10 phút) trở lên ⇒ đứng yên ({@code STATIONARY});</li>
 *   <li>điểm mới nhất đã cũ hơn {@code drone-stall-minutes} ⇒ mất tín hiệu ({@code SIGNAL_LOST}), vị trí là điểm cuối.</li>
 * </ul>
 * Chặng đi giao ({@code DEPARTED/EN_ROUTE/APPROACHING}) ⇒ tự mở sự cố "Drone dừng bất thường giữa chuyến" theo quy trình
 * rơi kiện. Chặng bay về trạm ⇒ drone "Lỗi" + phiếu kiểm tra cho KTV drone ngay, không chờ hạn bay về. Chuyến không có
 * điểm đo (vận hành tay, đơn DEMO) không xét. Drone đứng trong {@value #LOCKER_EXCLUSION_M} m quanh tủ gửi/tủ nhận/trạm
 * về là đang cất/hạ cánh, không tính.
 *
 * <p>Chế độ thử sự cố đứng yên ({@code app.drone.stall-test.enabled}) thay cách xét chặng đi giao: tính từ lúc chuẩn bị
 * cất cánh (LAUNCHING) tới trước khi tới tủ nhận, chỉ cần điểm đo GPS mới (điểm đo chỉ được lưu khi Pi nghe được
 * Pixhawk và GPS đã khoá 3D) — không cần autopilot báo đang bay, không xét toạ độ tủ, không mở sự cố mất tín hiệu.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DroneStallDetector {

    /// Sai số GPS khi drone treo tại chỗ (vài mét) — đi xa hơn mức này là drone còn di chuyển.
    static final double STATIONARY_RADIUS_M = 25;
    /// Quanh tủ / trạm drone đang cất, hạ cánh hoặc chờ ô tủ — không tính là dừng giữa chuyến.
    static final double LOCKER_EXCLUSION_M = 50;
    /// Chế độ thử: điểm đo mới nhất cũ hơn mức này ⇒ Pi không còn gửi GPS kèm kết nối Pixhawk, chưa kết luận gì.
    /// Rộng hơn chu kỳ lưu điểm tối đa (30 giây) để không bỏ lỡ.
    static final Duration TEST_FRESH_POINT = Duration.ofSeconds(60);
    private static final Set<String> OUTBOUND_TRACK_STAGES = Set.copyOf(DroneMissionProgressService.IN_FLIGHT_STAGES);
    private static final Set<String> RETURN_TRACK_STAGES = Set.of(DronePositionBroadcaster.RETURNING_STAGE);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    private final DroneMissionRepository missionRepository;
    private final LockerOrderRepository orderRepository;
    private final DroneFlightTrackPointRepository trackRepository;
    private final DroneParcelIncidentService incidentService;
    private final DroneReturnFlightService returnFlightService;
    private final AdminReferenceResolver references;
    private final OrderRules rules;

    /// Một lần phát hiện: lý do, drone dừng từ lúc nào, ở đâu.
    record Stall(String reason, LocalDateTime since, double latitude, double longitude, Duration duration) {
        boolean signalLost() {
            return DroneIncidentStates.STALL_SIGNAL_LOST.equals(reason);
        }
    }

    /// Một điểm đo (tách khỏi entity để kiểm thử thuần).
    record Sample(LocalDateTime at, double latitude, double longitude) {
        static Sample of(DroneFlightTrackPoint point) {
            return new Sample(point.getRecordedAt(), point.getLatitude(), point.getLongitude());
        }
    }

    @Scheduled(fixedDelayString = "${app.drone.stall.sweep-delay-ms:30000}",
            initialDelayString = "${app.drone.stall.sweep-initial-delay-ms:60000}")
    public void sweep() {
        sweep(LocalDateTime.now());
    }

    /// Một lượt quét tại thời điểm {@code now} (test gọi thẳng).
    public void sweep(LocalDateTime now) {
        int minutes = rules.droneStallMinutes();
        if (minutes <= 0) {
            return;
        }
        Duration limit = Duration.ofMinutes(minutes);
        boolean testMode = rules.droneStallTestEnabled();
        Set<String> outboundStates = testMode
                ? DroneParcelIncidentService.STALL_TEST_REPORTABLE_STATES
                : DroneParcelIncidentService.STALL_REPORTABLE_STATES;
        for (DroneMission mission : missionRepository.findByStatusIn(List.copyOf(outboundStates))) {
            try {
                if (testMode) {
                    checkOutboundTest(mission, now, limit);
                } else {
                    checkOutbound(mission, now, limit);
                }
            } catch (RuntimeException ex) {
                log.warn("Stall check of order {} failed: {}", mission.getOrderId(), ex.getMessage());
            }
        }
        for (DroneMission mission : missionRepository.findByReturnStatusIn(Set.of(DroneReturnFlightService.RETURNING))) {
            try {
                checkReturn(mission, now, limit);
            } catch (RuntimeException ex) {
                log.warn("Return stall check of order {} failed: {}", mission.getOrderId(), ex.getMessage());
            }
        }
    }

    private void checkOutbound(DroneMission mission, LocalDateTime now, Duration limit) {
        LockerOrder order = realOrder(mission);
        if (order == null) {
            return;
        }
        Stall stall = detect(mission.getOrderId(), OUTBOUND_TRACK_STAGES, null, now, limit).orElse(null);
        if (stall == null) {
            return;
        }
        Long sourceId = mission.getSourceLockerId() != null ? mission.getSourceLockerId() : order.getSourceLockerId();
        Long destinationId = order.getDestinationLockerId() != null ? order.getDestinationLockerId() : order.getLockerId();
        if (nearLocker(stall, sourceId, destinationId)) {
            return;
        }
        String stage = DroneMissionProgressService.stageLabel(mission.getStatus());
        String detail = describe(mission, stall, stage) + " — hệ thống tự mở sự cố";
        var created = incidentService.reportStall(mission.getOrderId(), new DroneParcelIncidentService.StallReport(
                stall.reason(), stall.since(), stall.latitude(), stall.longitude(), detail));
        if (created != null) {
            log.info("Drone {} stalled on order {} ({}): incident {}", mission.getDroneCode(), mission.getOrderId(),
                    stall.reason(), created.incidentCode());
        }
    }

    /// Chế độ thử sự cố đứng yên: chỉ dựa vào điểm GPS của chuyến, không xét toạ độ tủ.
    private void checkOutboundTest(DroneMission mission, LocalDateTime now, Duration limit) {
        if (realOrder(mission) == null) {
            return;
        }
        Stall stall = detectStationaryForTest(mission.getOrderId(), now, limit).orElse(null);
        if (stall == null) {
            return;
        }
        String stage = DroneMissionProgressService.stageLabel(mission.getStatus());
        String detail = describe(mission, stall, stage) + " — chế độ thử sự cố đứng yên, hệ thống tự mở sự cố";
        var created = incidentService.reportStall(mission.getOrderId(), new DroneParcelIncidentService.StallReport(
                stall.reason(), stall.since(), stall.latitude(), stall.longitude(), detail),
                DroneParcelIncidentService.STALL_TEST_REPORTABLE_STATES);
        if (created != null) {
            log.info("Stall test: drone {} stationary on order {}: incident {}", mission.getDroneCode(),
                    mission.getOrderId(), created.incidentCode());
        }
    }

    private Optional<Stall> detectStationaryForTest(Long orderId, LocalDateTime now, Duration limit) {
        DroneFlightTrackPoint newest = trackRepository
                .findFirstByOrderIdAndSourceAndStageInOrderByRecordedAtDescIdDesc(
                        orderId, DroneFlightTrackRecorder.DRONE, OUTBOUND_TRACK_STAGES)
                .orElse(null);
        if (newest == null || newest.getRecordedAt() == null) {
            return Optional.empty();
        }
        List<Sample> window = new ArrayList<>();
        trackRepository
                .findByOrderIdAndSourceAndStageInAndRecordedAtGreaterThanEqualOrderByRecordedAtAscIdAsc(
                        orderId, DroneFlightTrackRecorder.DRONE, OUTBOUND_TRACK_STAGES,
                        newest.getRecordedAt().minus(limit.multipliedBy(3)))
                .forEach(point -> window.add(Sample.of(point)));
        return analyzeTest(window, Sample.of(newest), now, limit);
    }

    /**
     * Thuần, cho chế độ thử: điểm mới nhất phải còn mới ({@link #TEST_FRESH_POINT}) — tức Pi vẫn đang gửi GPS và
     * nghe được Pixhawk — rồi mới xét đứng yên. Im lặng thì không kết luận (không mở sự cố mất tín hiệu).
     */
    static Optional<Stall> analyzeTest(List<Sample> window, Sample newest, LocalDateTime now, Duration limit) {
        if (Duration.between(newest.at(), now).compareTo(TEST_FRESH_POINT) > 0) {
            return Optional.empty();
        }
        return stationary(window, newest, limit);
    }

    private void checkReturn(DroneMission mission, LocalDateTime now, Duration limit) {
        if (realOrder(mission) == null || mission.getReturnStartedAt() == null) {
            return;
        }
        Stall stall = detect(mission.getOrderId(), RETURN_TRACK_STAGES, mission.getReturnStartedAt(), now, limit)
                .orElse(null);
        if (stall == null || nearLocker(stall, mission.getReturnStationId())) {
            return;
        }
        String detail = describe(mission, stall, "khi đang bay về trạm");
        if (returnFlightService.markStalled(mission.getOrderId(), detail)) {
            log.info("Drone {} stalled on its return flight (order {}, {})", mission.getDroneCode(),
                    mission.getOrderId(), stall.reason());
        }
    }

    /// Đơn thật (không phải DEMO) còn tồn tại; null nếu không xét.
    private LockerOrder realOrder(DroneMission mission) {
        LockerOrder order = orderRepository.findById(mission.getOrderId()).orElse(null);
        return order == null || "DEMO".equalsIgnoreCase(order.getFulfillmentMode()) ? null : order;
    }

    private Optional<Stall> detect(Long orderId, Set<String> stages, LocalDateTime notBefore, LocalDateTime now,
            Duration limit) {
        DroneFlightTrackPoint newest = trackRepository
                .findFirstByOrderIdAndSourceAndStageInOrderByRecordedAtDescIdDesc(
                        orderId, DroneFlightTrackRecorder.DRONE, stages)
                .orElse(null);
        if (newest == null || newest.getRecordedAt() == null
                || (notBefore != null && newest.getRecordedAt().isBefore(notBefore))) {
            // Chưa có điểm đo nào của chặng này: drone không gửi telemetry (vận hành tay) — không đoán.
            return Optional.empty();
        }
        // Đọc lùi tới 3 lần ngưỡng để lý do ghi đúng drone đã đứng yên bao lâu (không chỉ "10 phút").
        LocalDateTime since = newest.getRecordedAt().minus(limit.multipliedBy(3));
        if (notBefore != null && since.isBefore(notBefore)) {
            since = notBefore;
        }
        List<Sample> window = new ArrayList<>();
        trackRepository
                .findByOrderIdAndSourceAndStageInAndRecordedAtGreaterThanEqualOrderByRecordedAtAscIdAsc(
                        orderId, DroneFlightTrackRecorder.DRONE, stages, since)
                .forEach(point -> window.add(Sample.of(point)));
        return analyze(window, Sample.of(newest), now, limit);
    }

    /**
     * Thuần: {@code window} là các điểm cũ → mới, kết thúc bằng {@code newest}.
     * Mất tín hiệu được xét trước: drone im lặng thì không biết nó còn đứng yên hay không.
     */
    static Optional<Stall> analyze(List<Sample> window, Sample newest, LocalDateTime now, Duration limit) {
        Duration silent = Duration.between(newest.at(), now);
        if (silent.compareTo(limit) >= 0) {
            return Optional.of(new Stall(DroneIncidentStates.STALL_SIGNAL_LOST, newest.at(),
                    newest.latitude(), newest.longitude(), silent));
        }
        return stationary(window, newest, limit);
    }

    /// Các điểm gần nhất cùng nằm trong {@value #STATIONARY_RADIUS_M} m quanh điểm mới nhất kéo dài từ {@code limit}.
    private static Optional<Stall> stationary(List<Sample> window, Sample newest, Duration limit) {
        LocalDateTime earliest = newest.at();
        double[] anchor = {newest.latitude(), newest.longitude()};
        for (int i = window.size() - 1; i >= 0; i--) {
            Sample sample = window.get(i);
            if (DroneTelemetryService.distanceM(anchor, sample.latitude(), sample.longitude()) > STATIONARY_RADIUS_M) {
                break;
            }
            if (sample.at().isBefore(earliest)) {
                earliest = sample.at();
            }
        }
        Duration still = Duration.between(earliest, newest.at());
        if (still.compareTo(limit) >= 0) {
            return Optional.of(new Stall(DroneIncidentStates.STALL_STATIONARY, earliest,
                    newest.latitude(), newest.longitude(), still));
        }
        return Optional.empty();
    }

    private boolean nearLocker(Stall stall, Long... lockerIds) {
        List<Long> ids = java.util.Arrays.stream(lockerIds).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return false;
        }
        AdminReferenceResolver.Lookup<LockerInfo> lockers;
        try {
            lockers = references.lockers(ids);
        } catch (RuntimeException ex) {
            // Không tra được toạ độ tủ: chưa kết luận, lượt quét sau thử lại.
            return true;
        }
        for (Long id : ids) {
            LockerInfo locker = lockers.get(id);
            if (locker != null && locker.latitude() != null && locker.longitude() != null
                    && DroneTelemetryService.distanceM(new double[] {locker.latitude(), locker.longitude()},
                            stall.latitude(), stall.longitude()) <= LOCKER_EXCLUSION_M) {
                return true;
            }
        }
        return false;
    }

    private static String describe(DroneMission mission, Stall stall, String stage) {
        String drone = StringUtils.hasText(mission.getDroneCode()) ? mission.getDroneCode() : "#" + mission.getDroneUnitId();
        String where = String.format(Locale.ROOT, "%.6f, %.6f", stall.latitude(), stall.longitude());
        long minutes = Math.max(1, stall.duration().toMinutes());
        String at = StringUtils.hasText(stage) ? " (" + stage + ")" : "";
        return stall.signalLost()
                ? "Mất tín hiệu drone " + drone + " " + minutes + " phút giữa chuyến" + at
                        + "; vị trí cuối cùng " + where + " lúc " + CLOCK.format(stall.since())
                : "Drone " + drone + " đứng yên một chỗ " + minutes + " phút giữa chuyến" + at + " tại " + where;
    }
}
