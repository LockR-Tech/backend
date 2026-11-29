package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.audit.ActionLog;
import com.huynqb.laundrylocker.common.audit.RequestActor;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import org.springframework.beans.factory.ObjectProvider;

/// Helper dùng chung trong order-service để ghi ActionLog mà không làm phình constructor của service
/// (unit test khởi tạo tay vẫn giữ nguyên chữ ký constructor).
final class OrderActionAudit {

    private OrderActionAudit() {
    }

    static void record(
            ObjectProvider<ActionLog> actionLog,
            ActionLog.Entry entry,
            Long actorUserId,
            String roles) {
        ActionLog logger = actionLog == null ? null : actionLog.getIfAvailable();
        if (logger == null || entry == null) {
            return;
        }
        RequestActor actor = RequestActor.current();
        if (actor == null && actorUserId != null) {
            actor = new RequestActor(actorUserId, roles);
        }
        logger.record(entry, actor);
    }

    static void recordOrder(
            ObjectProvider<ActionLog> actionLog,
            String action,
            LockerOrder order,
            String from,
            String to,
            String note,
            Long actorUserId) {
        if (order == null) {
            return;
        }
        Long lockerId = order.getSourceLockerId() != null ? order.getSourceLockerId() : order.getLockerId();
        record(
                actionLog,
                ActionLog.Entry.of(action, "DRONE_ORDER", order.getId(), order.getOrderCode())
                        .locker(lockerId)
                        .change(from, to)
                        .note(note),
                actorUserId,
                null);
    }
}
