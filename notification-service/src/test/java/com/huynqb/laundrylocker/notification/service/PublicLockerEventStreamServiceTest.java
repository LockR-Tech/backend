package com.huynqb.laundrylocker.notification.service;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicLockerEventStreamServiceTest {

    @Test
    void subscribeAndPublishTrackSubscribersSafely() {
        PublicLockerEventStreamService service = new PublicLockerEventStreamService();

        SseEmitter emitter = service.subscribe(10L);
        assertThat(emitter).isNotNull();
        assertThat(service.subscriberCount(10L)).isEqualTo(1);

        service.publishLockerUpdate(10L, "LOCKER_AVAILABILITY_CHANGED");
        assertThat(service.subscriberCount(10L)).isEqualTo(1);

        emitter.complete();
        service.publishLockerUpdate(10L, "IOT_DEVICE_STATUS_CHANGED");
        assertThat(service.subscriberCount(10L)).isZero();
    }

    @Test
    void rejectNonPositiveLockerIds() {
        PublicLockerEventStreamService service = new PublicLockerEventStreamService();

        assertThatThrownBy(() -> service.subscribe(0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.subscribe(-1L))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
