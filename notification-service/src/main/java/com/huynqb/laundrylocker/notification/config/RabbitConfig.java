package com.huynqb.laundrylocker.notification.config;

import com.huynqb.laundrylocker.common.event.DomainEventNames;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.amqp.support.converter.SimpleMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class RabbitConfig {

    public static final String NOTIFICATION_QUEUE = "notification.events";

    @Bean
    TopicExchange laundryEventsExchange() {
        return new TopicExchange(DomainEventNames.EXCHANGE, true, false);
    }

    @Bean
    Queue notificationEventsQueue() {
        return new Queue(NOTIFICATION_QUEUE, true);
    }

    @Bean
    Binding orderStatusChangedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.ORDER_STATUS_CHANGED);
    }

    @Bean
    Binding paymentCompletedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.PAYMENT_COMPLETED);
    }

    @Bean
    Binding paymentFailedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.PAYMENT_FAILED);
    }

    @Bean
    Binding reportClaimedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.LOCKER_REPORT_CLAIMED);
    }

    @Bean
    Binding reportResolvedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.LOCKER_REPORT_RESOLVED);
    }

    @Bean
    Binding reportRoutedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.LOCKER_REPORT_ROUTED);
    }

    @Bean
    Binding doorLeftOpenBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.LOCKER_DOOR_LEFT_OPEN);
    }

    @Bean
    Binding reportAssignedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.LOCKER_REPORT_ASSIGNED);
    }

    @Bean
    Binding scheduleDueBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.LOCKER_SCHEDULE_DUE);
    }

    @Bean
    Binding deliveryStatusChangedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.DELIVERY_STATUS_CHANGED);
    }

    @Bean
    Binding orderCreatedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.ORDER_CREATED);
    }

    @Bean
    Binding orderRelocatedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.ORDER_BOX_RELOCATED);
    }

    @Bean
    Binding lockerLayoutUpdatedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.LOCKER_LAYOUT_UPDATED);
    }

    @Bean
    Binding lockerBoxFaultBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.LOCKER_BOX_FAULT);
    }

    @Bean
    Binding lockerAvailabilityChangedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.LOCKER_AVAILABILITY_CHANGED);
    }

    @Bean
    Binding technicianPresenceUpdatedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.TECHNICIAN_PRESENCE_UPDATED);
    }

    @Bean
    Binding loyaltyPointsChangedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.LOYALTY_POINTS_CHANGED);
    }

    @Bean
    Binding catalogChangedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.CATALOG_CHANGED);
    }

    @Bean
    Binding maintenanceChangedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.MAINTENANCE_CHANGED);
    }

    @Bean
    Binding adminDataChangedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.ADMIN_DATA_CHANGED);
    }

    @Bean
    Binding iotDeviceStatusChangedBinding(Queue notificationEventsQueue, TopicExchange laundryEventsExchange) {
        return BindingBuilder.bind(notificationEventsQueue).to(laundryEventsExchange).with(DomainEventNames.IOT_DEVICE_STATUS_CHANGED);
    }

    @Bean
    MessageConverter domainEventMessageConverter() {
        SimpleMessageConverter converter = new SimpleMessageConverter();
        converter.setAllowedListPatterns(
                List.of(
                        "com.huynqb.laundrylocker.common.event.*",
                        "java.lang.*",
                        "java.time.*",
                        "java.util.*"));
        return converter;
    }
}
