package com.huynqb.laundrylocker.notification.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Publishes zero-PII locker state change pings over Server-Sent Events (SSE)
 * so Kiosk screens running without a user JWT still synchronize in real time.
 */
@Slf4j
@Service
public class PublicLockerEventStreamService {

    private static final int MAX_SUBSCRIBERS_PER_LOCKER = 64;
    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<SseEmitter>> subscribers = new ConcurrentHashMap<>();

    public SseEmitter subscribe(Long lockerId) {
        if (lockerId == null || lockerId <= 0) {
            throw new IllegalArgumentException("lockerId must be positive");
        }
        SseEmitter emitter = new SseEmitter(0L);
        CopyOnWriteArrayList<SseEmitter> list =
                subscribers.computeIfAbsent(lockerId, ignored -> new CopyOnWriteArrayList<>());
        while (list.size() >= MAX_SUBSCRIBERS_PER_LOCKER) {
            SseEmitter oldest = list.remove(0);
            try {
                oldest.complete();
            } catch (Exception ignored) {
                // ignore stale emitter cleanup error
            }
        }
        list.add(emitter);

        Runnable remove = () -> removeEmitter(lockerId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(() -> {
            remove.run();
            emitter.complete();
        });
        emitter.onError(ex -> remove.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of(
                            "lockerId", lockerId,
                            "type", "CONNECTED",
                            "timestamp", LocalDateTime.now().toString()),
                            MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException ex) {
            remove.run();
        }
        return emitter;
    }

    public void publishLockerUpdate(Long lockerId, String eventType) {
        if (lockerId == null || lockerId <= 0) {
            return;
        }
        List<SseEmitter> list = subscribers.get(lockerId);
        if (list == null || list.isEmpty()) {
            return;
        }
        Map<String, Object> payload = Map.of(
                "lockerId", lockerId,
                "type", eventType == null ? "LOCKER_UPDATED" : eventType,
                "timestamp", LocalDateTime.now().toString());
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event()
                        .name("locker-update")
                        .data(payload, MediaType.APPLICATION_JSON));
            } catch (Exception ex) {
                log.debug("Removing dead SSE listener for locker {}: {}", lockerId, ex.getMessage());
                removeEmitter(lockerId, emitter);
            }
        }
    }

    @Scheduled(fixedDelay = 25000)
    public void sendKeepalive() {
        for (Map.Entry<Long, CopyOnWriteArrayList<SseEmitter>> entry : subscribers.entrySet()) {
            Long lockerId = entry.getKey();
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event().comment("keepalive"));
                } catch (Exception ex) {
                    removeEmitter(lockerId, emitter);
                }
            }
        }
    }

    int subscriberCount(Long lockerId) {
        List<SseEmitter> list = subscribers.get(lockerId);
        return list == null ? 0 : list.size();
    }

    private void removeEmitter(Long lockerId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = subscribers.get(lockerId);
        if (list == null) {
            return;
        }
        list.remove(emitter);
        if (list.isEmpty()) {
            subscribers.remove(lockerId, list);
        }
    }
}
