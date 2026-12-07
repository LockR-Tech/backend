package com.huynqb.laundrylocker.locker.repository;

import com.huynqb.laundrylocker.locker.model.MaintenanceInspectionLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MaintenanceInspectionLogRepository extends JpaRepository<MaintenanceInspectionLog, Long> {

    List<MaintenanceInspectionLog> findByScheduleIdOrderByCreatedAtDesc(Long scheduleId);

    Optional<MaintenanceInspectionLog> findFirstByScheduleIdOrderByCreatedAtDesc(Long scheduleId);

    List<MaintenanceInspectionLog> findByLockerIdOrderByCreatedAtDesc(Long lockerId);

    List<MaintenanceInspectionLog> findByLockerIdAndTechnicianIdOrderByCreatedAtDesc(Long lockerId, Long technicianId);

    List<MaintenanceInspectionLog> findByDroneUnitIdOrderByCreatedAtDesc(Long droneUnitId);

    List<MaintenanceInspectionLog> findByTechnicianIdOrderByCreatedAtDesc(Long technicianId);

    List<MaintenanceInspectionLog> findByCreatedReportId(Long createdReportId);

    List<MaintenanceInspectionLog> findByAdminCreatedReportId(Long adminCreatedReportId);

    List<MaintenanceInspectionLog> findByEscalatedReportId(Long escalatedReportId);

    List<MaintenanceInspectionLog> findAllByOrderByCreatedAtDesc();
}
