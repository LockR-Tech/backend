package com.huynqb.laundrylocker.locker.repository;

import com.huynqb.laundrylocker.locker.model.LockerReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

    /// Phiếu sự cố đang mở của một ô. Bỏ qua phiếu "mang đồ quá hạn về kho" (`STORAGE_RETRIEVAL`): đó là việc
    /// lấy đồ, không phải ô hỏng — không được gộp phiếu báo hỏng vào, cũng không dùng để khôi phục ô.
    default Optional<LockerReport> findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(Long boxId, List<String> statuses) {
        return findFaultReportsOfBox(boxId, statuses).stream().findFirst();
    }

    @Query("select r from LockerReport r where r.boxId = :boxId and r.status in :statuses"
            + " and (r.ticketType is null or r.ticketType <> 'STORAGE_RETRIEVAL') order by r.createdAt desc")
    List<LockerReport> findFaultReportsOfBox(@Param("boxId") Long boxId, @Param("statuses") List<String> statuses);

    /// Phiếu "mang đồ quá hạn về kho" của một đơn (mỗi đơn chỉ một phiếu đang mở).
    Optional<LockerReport> findFirstByOrderIdAndTicketTypeAndStatusInOrderByCreatedAtDesc(
            Long orderId, String ticketType, List<String> statuses);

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
