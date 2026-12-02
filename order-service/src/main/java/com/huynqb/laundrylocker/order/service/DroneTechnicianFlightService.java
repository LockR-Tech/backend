package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.PageResponse;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.dto.DroneTechnicianViews.FlightHistoryItem;
import com.huynqb.laundrylocker.order.dto.DroneUnitDto;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.service.AdminReferenceResolver.Lookup;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/// Lịch sử chuyến bay của một drone cho KTV drone phụ trách drone đó (F3-G19). Admin xem đầy đủ ở web
/// (`/api/admin/drone-orders?droneUnitId=`).
@Service
@RequiredArgsConstructor
public class DroneTechnicianFlightService {

    static final int MAX_PAGE_SIZE = 50;

    private final LockerDroneClient droneClient;
    private final DroneMissionRepository missionRepository;
    private final LockerOrderRepository orderRepository;
    private final AdminReferenceResolver references;

    @Transactional(readOnly = true)
    public PageResponse<FlightHistoryItem> flights(Long droneUnitId, Long userId, boolean admin, int page, int size) {
        if (!admin) {
            requireAssignedDrone(droneUnitId, userId);
        }
        int safeSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        Page<DroneMission> missions = missionRepository.findByDroneUnitIdOrderByIdDesc(
                droneUnitId, PageRequest.of(Math.max(0, page), safeSize));
        List<DroneMission> content = missions.getContent();
        Map<Long, LockerOrder> orders = orderRepository.findAllById(
                        content.stream().map(DroneMission::getOrderId).filter(Objects::nonNull).toList()).stream()
                .collect(Collectors.toMap(LockerOrder::getId, Function.identity()));
        Set<Long> lockerIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        for (DroneMission mission : content) {
            lockerIds.add(mission.getSourceLockerId());
            lockerIds.add(mission.getDestinationLockerId());
            userIds.add(mission.getAssignedByUserId());
        }
        lockerIds.remove(null);
        userIds.remove(null);
        Lookup<LockerInfo> lockers = references.lockers(lockerIds);
        Lookup<UserSummary> users = references.users(userIds);
        List<FlightHistoryItem> items = content.stream()
                .map(mission -> item(mission, orders.get(mission.getOrderId()), lockers, users, userId))
                .toList();
        return new PageResponse<>(items, missions.getNumber(), missions.getSize(),
                missions.getTotalElements(), missions.getTotalPages());
    }

    private void requireAssignedDrone(Long droneUnitId, Long userId) {
        DroneUnitDto drone;
        try {
            ApiResponse<DroneUnitDto> response = droneClient.getDroneUnit(droneUnitId);
            drone = response == null ? null : response.data();
        } catch (RuntimeException ex) {
            throw new BusinessException("DRONE_LOOKUP_FAILED", "Không tra được thông tin drone, thử lại sau",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (drone == null) {
            throw new BusinessException("DRONE_NOT_FOUND", "Không tìm thấy drone", HttpStatus.NOT_FOUND);
        }
        if (userId == null || !userId.equals(drone.assignedTechnicianId())) {
            throw new BusinessException("DRONE_NOT_ASSIGNED_TO_YOU",
                    "Chỉ KTV phụ trách drone này xem được lịch sử chuyến bay", HttpStatus.FORBIDDEN);
        }
    }

    private static FlightHistoryItem item(DroneMission mission, LockerOrder order, Lookup<LockerInfo> lockers,
            Lookup<UserSummary> users, Long userId) {
        LockerInfo source = lockers.get(mission.getSourceLockerId());
        LockerInfo destination = lockers.get(mission.getDestinationLockerId());
        UserSummary technician = users.get(mission.getAssignedByUserId());
        return new FlightHistoryItem(
                mission.getId(),
                mission.getOrderId(),
                order == null ? null : order.getOrderCode(),
                order == null ? null : order.getStatus(),
                order == null ? null : order.getDeliveryStage(),
                mission.getStatus(),
                mission.getFailedStage(),
                mission.getSourceLockerId(),
                source == null ? null : source.name(),
                mission.getDestinationLockerId(),
                destination == null ? null : destination.name(),
                mission.getPayloadWeightGrams(),
                mission.getBatteryPercentAtLaunch(),
                mission.getCreatedAt(),
                mission.getLaunchingAt(),
                mission.getLandedAt(),
                mission.getEndedAt() != null ? mission.getEndedAt() : mission.getDepositedAt(),
                technician == null || !StringUtils.hasText(technician.fullName()) ? null : technician.fullName(),
                userId != null && userId.equals(mission.getAssignedByUserId()));
    }
}
