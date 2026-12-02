package com.huynqb.laundrylocker.locker.repository;

import com.huynqb.laundrylocker.locker.model.LockerReport;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LockerReportRepository extends JpaRepository<LockerReport, Long> {

    List<LockerReport> findAllByOrderByCreatedAtDesc();

    List<LockerReport> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<LockerReport> findByUserIdAndOrderIdOrderByCreatedAtDesc(Long userId, Long orderId);

    List<LockerReport> findByUserIdAndOrderCodeOrderByCreatedAtDesc(Long userId, String orderCode);

    List<LockerReport> findByOrderIdOrderByCreatedAtDesc(Long orderId);

    List<LockerReport> findByOrderCodeOrderByCreatedAtDesc(String orderCode);

    List<LockerReport> findByStatusInOrderByCreatedAtDesc(List<String> statuses);

    List<LockerReport> findByDroneUnitIdAndStatusInOrderByCreatedAtDesc(
            Long droneUnitId, List<String> statuses);

    List<LockerReport> findByAssignedToUserIdOrderByCreatedAtDesc(Long assignedToUserId);

    /// KTV đang giữ một phiếu của tủ (iot-service cho dùng lệnh an toàn + xem nhật ký tủ, F3-G19).
    boolean existsByLockerIdAndAssignedToUserIdAndStatus(Long lockerId, Long assignedToUserId, String status);

    Optional<LockerReport> findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(Long boxId, List<String> statuses);

    Optional<LockerReport> findFirstByDroneUnitIdAndStatusInOrderByCreatedAtDesc(
            Long droneUnitId, List<String> statuses);

    Optional<LockerReport> findByExternalIncidentIdAndTicketType(Long externalIncidentId, String ticketType);

    boolean existsByDroneUnitIdAndStatusInAndIdNot(Long droneUnitId, List<String> statuses, Long id);

    long countByLockerIdAndStatusIn(Long lockerId, List<String> statuses);

    List<LockerReport> findByRoutedToUserIdAndStatusOrderByCreatedAtDesc(Long routedToUserId, String status);

    List<LockerReport> findByLockerIdAndStatusAndAssignedToUserIdIsNull(Long lockerId, String status);

    Optional<LockerReport> findFirstByLockerIdAndCategoryAndStatusInOrderByCreatedAtDesc(
            Long lockerId, String category, List<String> statuses);

    // Còn phiếu mở KHÁC trên cùng tài sản ⇒ chưa được khôi phục khi đóng một phiếu.
    boolean existsByBoxIdAndStatusInAndIdNot(Long boxId, List<String> statuses, Long id);

    boolean existsByLockerIdAndCategoryAndStatusInAndIdNot(
            Long lockerId, String category, List<String> statuses, Long id);

    boolean existsByLockerIdAndBlocksLockerTrueAndStatusIn(Long lockerId, List<String> statuses);

    boolean existsByLockerIdAndBlocksLockerTrueAndStatusInAndIdNot(Long lockerId, List<String> statuses, Long id);
}
