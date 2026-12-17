package com.huynqb.laundrylocker.order.repository;

import com.huynqb.laundrylocker.order.model.DroneFlightLogEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DroneFlightLogEventRepository extends JpaRepository<DroneFlightLogEvent, Long> {

    List<DroneFlightLogEvent> findByFlightLogIdOrderByOccurredAtAscIdAsc(Long flightLogId);

    void deleteByFlightLogId(Long flightLogId);
}
