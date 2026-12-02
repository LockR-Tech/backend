package com.huynqb.laundrylocker.order.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DroneUnitDto(
        Long id,
        Long lockerId,
        String code,
        String status,
        Integer batteryPercent,
        Boolean active,
        /// KTV drone phụ trách (locker-service `drone_units.assigned_technician_id`).
        Long assignedTechnicianId) {

    public DroneUnitDto(Long id, Long lockerId, String code, String status, Integer batteryPercent, Boolean active) {
        this(id, lockerId, code, status, batteryPercent, active, null);
    }
}
