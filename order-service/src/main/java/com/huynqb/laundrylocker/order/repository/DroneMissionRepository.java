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

    /// F1-G19 — nhiệm vụ có drone đang bay về trạm (RETURNING) hoặc quá hạn chưa về (OVERDUE).
    List<DroneMission> findByReturnStatusIn(java.util.Collection<String> returnStatuses);

    Optional<DroneMission> findFirstByDroneCodeAndReturnStatusInOrderByIdDesc(
            String droneCode, java.util.Collection<String> returnStatuses);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select m from DroneMission m where m.orderId = :orderId")
    Optional<DroneMission> findByOrderIdForUpdate(@org.springframework.data.repository.query.Param("orderId") Long orderId);
}
