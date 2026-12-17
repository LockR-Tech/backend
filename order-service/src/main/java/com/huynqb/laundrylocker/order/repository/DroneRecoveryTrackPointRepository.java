package com.huynqb.laundrylocker.order.repository;

import com.huynqb.laundrylocker.order.model.DroneRecoveryTrackPoint;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DroneRecoveryTrackPointRepository extends JpaRepository<DroneRecoveryTrackPoint, Long> {
    List<DroneRecoveryTrackPoint> findByIncidentIdOrderByRecordedAtAscIdAsc(Long incidentId);

    Optional<DroneRecoveryTrackPoint> findFirstByIncidentIdOrderByRecordedAtDescIdDesc(Long incidentId);

    long countByIncidentId(Long incidentId);
}
