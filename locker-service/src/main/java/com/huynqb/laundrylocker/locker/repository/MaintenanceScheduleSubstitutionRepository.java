package com.huynqb.laundrylocker.locker.repository;

import com.huynqb.laundrylocker.locker.model.MaintenanceScheduleSubstitution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface MaintenanceScheduleSubstitutionRepository
        extends JpaRepository<MaintenanceScheduleSubstitution, Long> {

    List<MaintenanceScheduleSubstitution> findByScheduleIdAndStatusOrderByCreatedAtDesc(Long scheduleId, String status);

    List<MaintenanceScheduleSubstitution> findByScheduleIdAndStatusInOrderByCreatedAtDesc(
            Long scheduleId, Collection<String> statuses);

    List<MaintenanceScheduleSubstitution> findByStatus(String status);

    List<MaintenanceScheduleSubstitution> findBySubstituteTechnicianIdAndStatusInOrderByCreatedAtDesc(
            Long substituteTechnicianId, Collection<String> statuses);

    List<MaintenanceScheduleSubstitution> findByScheduleIdAndSubstituteTechnicianIdAndStatusInOrderByCreatedAtDesc(
            Long scheduleId, Long substituteTechnicianId, Collection<String> statuses);
}
