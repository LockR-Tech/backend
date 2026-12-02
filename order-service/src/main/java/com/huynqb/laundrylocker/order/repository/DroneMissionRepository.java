package com.huynqb.laundrylocker.order.repository;

import com.huynqb.laundrylocker.order.model.DroneMission;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DroneMissionRepository extends JpaRepository<DroneMission, Long> {

    Optional<DroneMission> findByOrderId(Long orderId);

    List<DroneMission> findByStatusIn(List<String> statuses);

    List<DroneMission> findByOrderIdIn(java.util.Collection<Long> orderIds);

    /// KTV còn nhiệm vụ đang chạy (chờ nạp → đang bay) thì chưa rảnh để đi lấy hàng.
    List<DroneMission> findByAssignedByUserIdAndStatusIn(
            Long assignedByUserId, java.util.Collection<String> statuses);

    /// Mọi nhiệm vụ một KTV đã nhận — lịch sử đơn đã xong của KTV (F3-G19).
    List<DroneMission> findByAssignedByUserId(Long assignedByUserId);

    /// Các chuyến của một drone, mới nhất trước — lịch sử chuyến bay cho KTV phụ trách (F3-G19).
    org.springframework.data.domain.Page<DroneMission> findByDroneUnitIdOrderByIdDesc(
            Long droneUnitId, org.springframework.data.domain.Pageable pageable);

    /// Nhiệm vụ đang bay của một drone — telemetry chỉ biết mã drone, không biết đơn.
    Optional<DroneMission> findFirstByDroneCodeAndStatusInOrderByIdDesc(String droneCode, List<String> statuses);
}
