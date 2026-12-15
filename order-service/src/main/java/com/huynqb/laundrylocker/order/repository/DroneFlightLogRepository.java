package com.huynqb.laundrylocker.order.repository;

import com.huynqb.laundrylocker.order.model.DroneFlightLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface DroneFlightLogRepository
        extends JpaRepository<DroneFlightLog, Long>, JpaSpecificationExecutor<DroneFlightLog> {

    Optional<DroneFlightLog> findByDroneCodeAndSessionId(String droneCode, String sessionId);

    List<DroneFlightLog> findByOrderIdOrderByStartedAtAscIdAsc(Long orderId);

    @Query("select distinct l.droneCode from DroneFlightLog l order by l.droneCode")
    List<String> findDistinctDroneCodes();
}
