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

    List<DroneFlightLog> findByMissionId(Long missionId);

    @Query("select count(l) > 0 from DroneFlightLog l where l.missionId = :missionId and l.sessionId not like 'demo-%' and l.sessionId not like 'live-%'")
    boolean existsRealByMissionId(Long missionId);

    @Query("select distinct l.droneCode from DroneFlightLog l order by l.droneCode")
    List<String> findDistinctDroneCodes();
}
