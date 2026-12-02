package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.DroneFlightControlViews;
import com.huynqb.laundrylocker.order.dto.DroneTechnicianViews.MyStations;
import com.huynqb.laundrylocker.order.dto.DroneTechnicianViews.SuspendStationRequest;
import com.huynqb.laundrylocker.order.dto.DroneUnitDto;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.DroneTechnicianPresence;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.DroneTechnicianPresenceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * KTV drone tạm dừng bay ở trạm mình đang trực (F3-G19): thời tiết xấu, có người vào bãi đáp…
 *
 * <p>Chỉ được dừng, không được mở lại — mở lại vẫn là việc của admin ở trang Thời tiết & bay. Phải đang trong ca, và
 * trạm phải là trạm của drone mình phụ trách hoặc một đầu của chuyến mình đang chạy. Trạm đang dừng thì không ghi đè
 * lý do / giờ mở lại admin đã đặt. Mỗi lần dừng ghi lịch sử dừng / mở với người thao tác là KTV và báo cho mọi admin.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DroneTechnicianStationService {

    private final DroneTechnicianPresenceRepository presenceRepository;
    private final DroneMissionRepository missionRepository;
    private final LockerDroneClient droneClient;
    private final DroneFlightControl flightControl;
    private final AdminReferenceResolver references;
    private final UserClient userClient;
    private final NotificationClient notificationClient;

    public MyStations mine(Long userId) {
        boolean onDuty = userId != null && presenceRepository.findById(userId)
                .map(DroneTechnicianPresence::isOnDuty).orElse(false);
        return new MyStations(onDuty, List.copyOf(stationsOf(userId)));
    }

    /// Không có @Transactional: lệnh dừng của {@link DroneFlightControl#suspend} commit trước khi báo admin.
    public DroneFlightControlViews.StationSuspension suspend(Long lockerId, SuspendStationRequest request, Long userId) {
        if (lockerId == null) {
            throw new BusinessException("DRONE_STATION_REQUIRED", "Station locker id is required");
        }
        MyStations mine = mine(userId);
        if (!mine.onDuty()) {
            throw new BusinessException("DRONE_STATION_OFF_DUTY",
                    "Vào ca trước khi tạm dừng bay ở trạm", HttpStatus.FORBIDDEN);
        }
        if (!mine.lockerIds().contains(lockerId)) {
            throw new BusinessException("DRONE_STATION_NOT_YOURS",
                    "Bạn chỉ tạm dừng được trạm của drone mình phụ trách hoặc trạm của chuyến mình đang chạy",
                    HttpStatus.FORBIDDEN);
        }
        String note = request == null || request.note() == null ? null : request.note().strip();
        if (!StringUtils.hasText(note)) {
            throw new BusinessException("DRONE_STATION_NOTE_REQUIRED", "Ghi rõ vì sao cần dừng bay ở trạm");
        }
        if (flightControl.suspended(lockerId)) {
            throw new BusinessException("DRONE_STATION_ALREADY_SUSPENDED",
                    "Trạm này đang tạm dừng bay rồi", HttpStatus.CONFLICT);
        }
        var suspension = flightControl.suspend(lockerId,
                new DroneFlightControlViews.SuspendStationRequest(request.reason(), note, null), userId);
        notifyAdmins(lockerId, suspension, userId);
        return suspension;
    }

    private Set<Long> stationsOf(Long userId) {
        Set<Long> lockerIds = new TreeSet<>();
        if (userId == null) {
            return lockerIds;
        }
        try {
            ApiResponse<List<DroneUnitDto>> drones = droneClient.listDroneUnits(null);
            if (drones != null && drones.data() != null) {
                for (DroneUnitDto drone : drones.data()) {
                    if (drone != null && userId.equals(drone.assignedTechnicianId())
                            && !Boolean.FALSE.equals(drone.active()) && drone.lockerId() != null) {
                        lockerIds.add(drone.lockerId());
                    }
                }
            }
        } catch (RuntimeException ex) {
            log.warn("Cannot list drones of technician {}: {}", userId, ex.getMessage());
        }
        for (DroneMission mission : missionRepository.findByAssignedByUserIdAndStatusIn(
                userId, DronePickupService.ACTIVE_MISSION)) {
            if (mission.getSourceLockerId() != null) {
                lockerIds.add(mission.getSourceLockerId());
            }
            if (mission.getDestinationLockerId() != null) {
                lockerIds.add(mission.getDestinationLockerId());
            }
        }
        return lockerIds;
    }

    private void notifyAdmins(Long lockerId, DroneFlightControlViews.StationSuspension suspension, Long userId) {
        try {
            LockerInfo locker = references.lockers(Set.of(lockerId)).get(lockerId);
            UserSummary technician = references.users(Set.of(userId)).get(userId);
            String station = locker == null || !StringUtils.hasText(locker.name()) ? "#" + lockerId : locker.name();
            String who = technician == null || !StringUtils.hasText(technician.fullName())
                    ? "KTV drone #" + userId : "KTV " + technician.fullName();
            String title = "KTV dừng bay ở trạm " + station;
            String message = who + " tạm dừng bay ở trạm " + station + " (" + suspension.reasonLabel() + "): "
                    + suspension.note() + ". Chỉ admin mở lại được, ở trang Thời tiết & bay.";
            ApiResponse<List<UserSummary>> admins = userClient.getUsersByRole("ADMIN");
            for (UserSummary admin : admins == null || admins.data() == null ? List.<UserSummary>of() : admins.data()) {
                try {
                    notificationClient.requestNotification(new NotificationRequest(
                            admin.id(), title, message, "DRONE_STATION_SUSPENDED", lockerId, "DRONE_STATION"));
                } catch (RuntimeException ignored) {
                    // Lịch sử dừng / mở ở trang Thời tiết & bay vẫn ghi KTV đã dừng; thông báo chỉ là kênh báo nhanh.
                }
            }
        } catch (RuntimeException ex) {
            log.warn("Cannot notify admins that technician {} suspended station {}: {}", userId, lockerId,
                    ex.getMessage());
        }
    }
}
