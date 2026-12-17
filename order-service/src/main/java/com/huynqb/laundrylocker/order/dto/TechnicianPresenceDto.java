package com.huynqb.laundrylocker.order.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record TechnicianPresenceDto(
        Long userId,
        String technicianType,
        Boolean onDuty,
        Double latitude,
        Double longitude,
        Double accuracyM) {
}
