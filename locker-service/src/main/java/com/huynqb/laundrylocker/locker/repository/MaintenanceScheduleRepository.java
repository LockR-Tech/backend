package com.huynqb.laundrylocker.locker.repository;

import com.huynqb.laundrylocker.locker.model.MaintenanceSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface MaintenanceScheduleRepository extends JpaRepository<MaintenanceSchedule, Long> {

    List<MaintenanceSchedule> findByActiveTrueOrderByNextDueAtAsc();

    /// Toàn bộ lịch chưa bị xoá mềm (bao gồm cả lịch đã kết thúc tự nhiên).
    List<MaintenanceSchedule> findByDeletedAtIsNullOrderByNextDueAtAsc();

    /// Lịch Admin đã xoá mềm — vẫn hiện ở nhóm "Đã kết thúc" (kèm lý do xoá) và trong lịch sử của KTV phụ trách.
    List<MaintenanceSchedule> findByDeletedAtIsNotNullOrderByDeletedAtDesc();

    List<MaintenanceSchedule> findByPendingReportId(Long pendingReportId);

    /// Lịch chưa xoá của một tủ / một drone — đồng bộ KTV phụ trách lịch theo KTV phụ trách thiết bị.
    List<MaintenanceSchedule> findByLockerIdAndDeletedAtIsNull(Long lockerId);

    List<MaintenanceSchedule> findByDroneUnitIdAndDeletedAtIsNull(Long droneUnitId);

    /**
     * Lịch Drone đang giữ drone ở MAINTENANCE: KTV đã bấm "Bắt đầu kiểm tra" và quản trị viên chưa ghi nhận ĐẠT.
     * Không lọc `active` vì lịch một lần chuyển inactive ngay khi KTV nộp biên bản, trong lúc vẫn chờ nghiệm thu.
     */
    boolean existsByDroneUnitIdAndInspectionStartedAtIsNotNullAndDeletedAtIsNull(Long droneUnitId);

    List<MaintenanceSchedule> findByDroneUnitIdAndInspectionStartedAtIsNotNullAndDeletedAtIsNull(Long droneUnitId);

    /** Kiểm tra tủ còn phiếu bảo trì một lần đang chờ nghiệm thu hay không. */
    boolean existsByLockerIdAndActiveTrueAndIntervalDaysAndLastDoneAtIsNull(Long lockerId, Integer intervalDays);

    List<MaintenanceSchedule> findByLockerIdAndActiveTrueAndIntervalDaysAndLastDoneAtIsNull(
            Long lockerId, Integer intervalDays);

    List<MaintenanceSchedule> findByDroneUnitIdAndActiveTrueAndIntervalDaysAndLastDoneAtIsNull(
            Long droneUnitId, Integer intervalDays);

    /// Các lịch bảo trì đang hiệu lực (chưa xoá mềm) của danh sách Drone thuộc cùng 1 trạm.
    List<MaintenanceSchedule> findByDroneUnitIdInAndActiveTrueAndDeletedAtIsNullOrderByNextDueAtAsc(
            java.util.Collection<Long> droneUnitIds);

    /// Lịch sắp/đã tới hạn mà kỳ hiện tại chưa được nhắc.
    List<MaintenanceSchedule> findByActiveTrueAndLastDueNotifiedAtIsNullAndNextDueAtBefore(LocalDateTime cutoff);

    /// Lịch đang hoạt động chưa xoá mềm có hạn kiểm tra trước mốc cutoff (1 ngày trước hạn, hôm nay, hoặc quá hạn).
    List<MaintenanceSchedule> findByActiveTrueAndDeletedAtIsNullAndNextDueAtBefore(LocalDateTime cutoff);

    /// Đánh dấu đã nhắc có điều kiện — nhiều instance cùng chạy job thì chỉ một bên nhắc.
    @Modifying
    @Query("update MaintenanceSchedule s set s.lastDueNotifiedAt = :now "
            + "where s.id = :id and s.lastDueNotifiedAt is null")
    int markDueNotified(@Param("id") Long id, @Param("now") LocalDateTime now);

    /// Đánh dấu đã nhắc trong ngày hôm nay (theo mốc đầu ngày VN) để hỗ trợ nhắc 1 ngày trước hạn,
    /// đúng ngày hạn và lặp hằng ngày khi quá hạn mà không bị gửi trùng khi nhiều instance cùng chạy.
    @Modifying
    @Query("update MaintenanceSchedule s set s.lastDueNotifiedAt = :now "
            + "where s.id = :id and (s.lastDueNotifiedAt is null or s.lastDueNotifiedAt < :dayStart)")
    int markDueNotifiedForDay(
            @Param("id") Long id,
            @Param("now") LocalDateTime now,
            @Param("dayStart") LocalDateTime dayStart);
}
