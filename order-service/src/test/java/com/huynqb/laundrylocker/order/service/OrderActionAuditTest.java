package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.audit.ActionLog;
import com.huynqb.laundrylocker.common.audit.RequestActor;
import com.huynqb.laundrylocker.common.event.DomainEvent;
import com.huynqb.laundrylocker.common.event.DomainEventNames;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderActionAuditTest {

    @Test
    @SuppressWarnings("unchecked")
    void recordOrderPublishesDroneOrderAuditEventWithActorAndStage() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        ObjectProvider<RabbitTemplate> rabbitProvider = mock(ObjectProvider.class);
        when(rabbitProvider.getIfAvailable()).thenReturn(rabbitTemplate);

        ActionLog actionLog = new ActionLog(rabbitProvider, "order-service");
        ObjectProvider<ActionLog> auditProvider = mock(ObjectProvider.class);
        when(auditProvider.getIfAvailable()).thenReturn(actionLog);

        LockerOrder order = new LockerOrder();
        order.setId(42L);
        order.setOrderCode("ORD-20261129-DRN42");
        order.setSourceLockerId(7L);

        RequestActor.runAs(new RequestActor(19L, "DRONE_TECHNICIAN"), () ->
                OrderActionAudit.recordOrder(
                        auditProvider, "DRONE_LAUNCHED", order, "READY_TO_LAUNCH", "LAUNCHING", "DRN-01", 19L));

        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(rabbitTemplate).convertAndSend(
                eq(DomainEventNames.EXCHANGE), eq(DomainEventNames.ADMIN_ACTION_LOGGED), captor.capture());

        DomainEvent event = captor.getValue();
        assertEquals("DRONE_LAUNCHED", event.payload().get("action"));
        assertEquals("DRONE_ORDER", event.payload().get("targetType"));
        assertEquals(42L, event.payload().get("targetId"));
        assertEquals("ORD-20261129-DRN42", event.payload().get("targetLabel"));
        assertEquals(7L, event.payload().get("lockerId"));
        assertEquals("READY_TO_LAUNCH", event.payload().get("fromValue"));
        assertEquals("LAUNCHING", event.payload().get("toValue"));
        assertEquals("DRN-01", event.payload().get("note"));
        assertEquals(19L, event.payload().get("actorUserId"));
        assertEquals("DRONE_TECHNICIAN", event.payload().get("actorRoles"));
    }
}
