package com.huynqb.laundrylocker.order.repository;

import com.huynqb.laundrylocker.order.model.DroneParcelIncident;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DroneParcelIncidentRepository extends JpaRepository<DroneParcelIncident, Long> {
    Optional<DroneParcelIncident> findByIncidentCode(String incidentCode);
    Optional<DroneParcelIncident> findByOrderId(Long orderId);
    /// Sự cố của các đơn trong một trang danh sách admin (nạp theo lô).
    List<DroneParcelIncident> findByOrderIdIn(java.util.Collection<Long> orderIds);
    Optional<DroneParcelIncident> findByIdempotencyKey(String idempotencyKey);
    /// Sự cố mà đơn này là đơn giao lại của nó.
    Optional<DroneParcelIncident> findFirstByRedeliveryOrderId(Long redeliveryOrderId);

    /// KTV thu hồi / đội bay nhập PIN trực tiếp tại màn hình tủ kiosk để mở ô giữ kiện rơi.
    Optional<DroneParcelIncident> findFirstByRecoveryBoxPinAndRecoveryBoxIdIsNotNull(String recoveryBoxPin);

    List<DroneParcelIncident> findByRecoveryBoxIdIsNotNullAndRecoveryStationHoldUntilBefore(
            java.time.LocalDateTime deadline);
    List<DroneParcelIncident> findByRecoveryBoxIdIsNotNull();
    List<DroneParcelIncident> findAllByOrderByCreatedAtDesc();
    List<DroneParcelIncident> findAllByOrderByUpdatedAtDesc();
    List<DroneParcelIncident> findByReportedByUserIdOrRecoveryAssignedToUserIdOrderByCreatedAtDesc(
            Long reportedByUserId, Long recoveryAssignedToUserId);
    List<DroneParcelIncident> findByReportedByUserIdOrRecoveryAssignedToUserIdOrderByUpdatedAtDesc(
            Long reportedByUserId, Long recoveryAssignedToUserId);
    List<DroneParcelIncident> findByRecoveryAssignedToUserIdOrderByCreatedAtDesc(Long userId);
    List<DroneParcelIncident> findByRecoveryAssignedToUserIdOrderByUpdatedAtDesc(Long userId);

    /// Các sự cố KTV đang tiếp nhận / tìm kiếm để lưu lại hành trình GPS phục vụ tracking & xem lại.
    List<DroneParcelIncident> findByRecoveryAssignedToUserIdAndRecoveryStatusIn(
            Long recoveryAssignedToUserId, java.util.Collection<String> recoveryStatuses);

    /// Sự cố liên quan tới một KTV drone: người báo, người được giao thu hồi, hoặc người đã tiếp
    /// nhận chuyến bay có sự cố.
    @Query("select i from DroneParcelIncident i where i.reportedByUserId = :userId"
            + " or i.recoveryAssignedToUserId = :userId"
            + " or i.missionId in (select m.id from DroneMission m where m.assignedByUserId = :userId)"
            + " order by i.updatedAt desc, i.createdAt desc, i.id desc")
    List<DroneParcelIncident> findVisibleToDroneTechnician(@Param("userId") Long userId);

    /// Sự cố trên đơn của khách (người gửi hoặc người nhận theo tài khoản hoặc số điện thoại) —
    /// khớp đúng quy tắc hiển thị "Đơn của tôi" và "Hàng chờ nhận" (`findIncoming`).
    @Query("select i from DroneParcelIncident i where i.orderId in"
            + " (select o.id from LockerOrder o where o.userId = :userId"
            + " or o.receiverUserId = :userId or o.receiverId = :userId"
            + " or replace(replace(replace(replace(replace(o.receiverPhone, ' ', ''), '-', ''), '.', ''), '(', ''), ')', '')"
            + " in :phones)"
            + " order by i.updatedAt desc, i.id desc")
    List<DroneParcelIncident> findVisibleToCustomer(
            @Param("userId") Long userId,
            @Param("phones") java.util.Collection<String> phones);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from DroneParcelIncident i where i.id = :id")
    Optional<DroneParcelIncident> findByIdForUpdate(@Param("id") Long id);
}

