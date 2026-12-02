package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.model.LockerOrder;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Quy tắc F1.02: đội bay chỉ tiếp nhận và chỉ phóng khi đơn đã trả đủ — API phải nói đúng điều đó.
class OrderNextActionsDroneTest {

    @Test
    void unpaidDroneOrderWaitingForDispatchMustBePaidFirst() {
        LockerOrder order = drone("AWAITING_DISPATCH", "AWAITING_DISPATCH", "UNPAID");

        assertEquals("PAY_FOR_DRONE", OrderNextActions.nextAction(order));
        assertTrue(OrderNextActions.paymentRequired(order));
    }

    @Test
    void weightSurchargeOwedAfterLoadingAlsoRequiresPayment() {
        LockerOrder order = drone("AWAITING_DISPATCH", "ACCEPTED", "UNPAID");

        assertEquals("PAY_FOR_DRONE", OrderNextActions.nextAction(order));
        assertTrue(OrderNextActions.paymentRequired(order));
    }

    @Test
    void paidDroneOrderJustWaitsForTheFlightTeam() {
        LockerOrder order = drone("AWAITING_DISPATCH", "AWAITING_DISPATCH", "PAID");
        order.setParcelDroppedAt(java.time.LocalDateTime.now());

        assertEquals("WAIT_FOR_DRONE", OrderNextActions.nextAction(order));
        assertFalse(OrderNextActions.paymentRequired(order));
    }

    @Test
    void dropReportedOrderPointsToTheIncidentInsteadOfTheFlightTeam() {
        LockerOrder order = drone("AWAITING_DISPATCH", "DROP_REPORTED", "PAID");
        order.setParcelDroppedAt(java.time.LocalDateTime.now());

        assertEquals("INCIDENT_IN_PROGRESS", OrderNextActions.nextAction(order));
        assertFalse(OrderNextActions.paymentRequired(order));
    }

    @Test
    void paidDroneOrderFirstNeedsTheParcelInTheSourceCell() {
        LockerOrder order = drone("AWAITING_DISPATCH", "AWAITING_DISPATCH", "PAID");

        assertEquals("DROP_PARCEL_FOR_DRONE", OrderNextActions.nextAction(order));
        assertFalse(OrderNextActions.paymentRequired(order));
    }

    @Test
    void homePickupOrderWaitsForTheTechnicianThenForTheDrone() {
        LockerOrder order = drone("AWAITING_DISPATCH", "AWAITING_DISPATCH", "PAID");
        order.setPickupLatitude(10.7);
        assertEquals("WAIT_FOR_PICKUP", OrderNextActions.nextAction(order));

        order.setDeliveryStage("PICKUP_ASSIGNED");
        assertEquals("WAIT_FOR_PICKUP", OrderNextActions.nextAction(order));

        order.setDeliveryStage("PICKED_UP");
        assertEquals("WAIT_FOR_DRONE", OrderNextActions.nextAction(order));
    }

    @Test
    void canceledOrRefundedDroneOrderAsksForNothing() {
        assertFalse(OrderNextActions.paymentRequired(drone("CANCELED", "CANCELED", "UNPAID")));
        assertFalse(OrderNextActions.paymentRequired(drone("CANCELED", "CANCELED", "REFUNDED")));
        assertEquals("CANCELED", OrderNextActions.nextAction(drone("CANCELED", "CANCELED", "UNPAID")));
    }

    @Test
    void initializedStandardOrderDropsOnlyWhenAlreadyPaidOrZeroDue() {
        LockerOrder unpaid = new LockerOrder();
        unpaid.setType("STORAGE");
        unpaid.setStatus("INITIALIZED");
        unpaid.setPaymentStatus("UNPAID");
        unpaid.setTotalPrice(BigDecimal.valueOf(4500));
        assertEquals("PAY_AND_DROP", OrderNextActions.nextAction(unpaid));
        assertTrue(OrderNextActions.paymentRequired(unpaid));

        LockerOrder paid = new LockerOrder();
        paid.setType("STORAGE");
        paid.setStatus("INITIALIZED");
        paid.setPaymentStatus("PAID");
        paid.setTotalPrice(BigDecimal.valueOf(4500));
        assertEquals("DROP_ITEMS", OrderNextActions.nextAction(paid));
        assertFalse(OrderNextActions.paymentRequired(paid));

        LockerOrder paidByAmount = new LockerOrder();
        paidByAmount.setType("RENTAL");
        paidByAmount.setStatus("INITIALIZED");
        paidByAmount.setPaymentStatus("UNPAID");
        paidByAmount.setTotalPrice(BigDecimal.valueOf(4500));
        paidByAmount.setPaidAmount(BigDecimal.valueOf(4500));
        assertEquals("DROP_ITEMS", OrderNextActions.nextAction(paidByAmount));
        assertFalse(OrderNextActions.paymentRequired(paidByAmount));
    }

    private static LockerOrder drone(String status, String stage, String paymentStatus) {
        LockerOrder order = new LockerOrder();
        order.setType("DRONE_DELIVERY");
        order.setStatus(status);
        order.setDeliveryStage(stage);
        order.setPaymentStatus(paymentStatus);
        return order;
    }
}
