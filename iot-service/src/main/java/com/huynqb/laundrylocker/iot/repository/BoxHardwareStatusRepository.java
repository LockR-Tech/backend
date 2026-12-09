package com.huynqb.laundrylocker.iot.repository;

import com.huynqb.laundrylocker.iot.model.BoxHardwareStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

public interface BoxHardwareStatusRepository extends JpaRepository<BoxHardwareStatus, Long> {

    List<BoxHardwareStatus> findAllByOrderByLastReportedAtDesc();

    List<BoxHardwareStatus> findByLockerIdOrderByLastReportedAtDesc(Long lockerId);

    /// F3-G26: ô có cửa mở từ trước `openedBefore` mà chưa báo cho lần mở này.
    List<BoxHardwareStatus> findByHwStateAndOpenSinceBeforeAndDoorAlertSentAtIsNull(
            String hwState, LocalDateTime openedBefore);

    /// Nhận việc báo một lần mở cửa: chỉ ghi khi cửa vẫn đang ở đúng lần mở đó và chưa ai báo, nên cửa vừa
    /// đóng (open_since đã xoá) hay một máy khác đã nhận thì trả 0 và không báo trùng.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update BoxHardwareStatus h set h.doorAlertSentAt = :sentAt "
            + "where h.boxId = :boxId and h.openSince = :openSince and h.doorAlertSentAt is null")
    int claimDoorAlert(
            @Param("boxId") Long boxId,
            @Param("openSince") LocalDateTime openSince,
            @Param("sentAt") LocalDateTime sentAt);

    /// Báo không đi được (locker-service lỗi) ⇒ trả lại để lượt quét sau thử tiếp.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update BoxHardwareStatus h set h.doorAlertSentAt = null "
            + "where h.boxId = :boxId and h.doorAlertSentAt = :sentAt")
    int releaseDoorAlert(@Param("boxId") Long boxId, @Param("sentAt") LocalDateTime sentAt);
}
