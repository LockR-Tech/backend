package com.huynqb.laundrylocker.order.repository;

import com.huynqb.laundrylocker.order.model.DroneRecoveryOffer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DroneRecoveryOfferRepository extends JpaRepository<DroneRecoveryOffer, Long> {

    /// Gần nhất trước — thứ tự hiện trên bản đồ admin.
    List<DroneRecoveryOffer> findByIncidentIdOrderByDistanceMAscIdAsc(Long incidentId);

    List<DroneRecoveryOffer> findByIncidentIdInOrderByDistanceMAscIdAsc(Collection<Long> incidentIds);

    Optional<DroneRecoveryOffer> findByIncidentIdAndTechnicianId(Long incidentId, Long technicianId);

    List<DroneRecoveryOffer> findByTechnicianIdAndStatus(Long technicianId, String status);
}
