package com.huynqb.laundrylocker.notification.controller;

import com.huynqb.laundrylocker.notification.service.PublicLockerEventStreamService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Public SSE stream exposing only non-PII locker refresh signals so unauthenticated
 * Kiosk screens react immediately to box, door, maintenance, and order changes.
 */
@RestController
@RequiredArgsConstructor
public class PublicLockerEventsController {

    private final PublicLockerEventStreamService publicLockerEventStreamService;

    @GetMapping(value = "/api/notifications/public/lockers/{lockerId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> streamLockerEvents(@PathVariable Long lockerId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Accel-Buffering", "no")
                .body(publicLockerEventStreamService.subscribe(lockerId));
    }
}
