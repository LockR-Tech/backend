package com.huynqb.laundrylocker.order.repository;

import com.huynqb.laundrylocker.order.model.DroneParcelIncident;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/// Điều kiện lọc cho tìm kiếm đơn phía admin. Hàm trả null khi tham số rỗng.
public final class OrderSpecifications {

    private OrderSpecifications() {
    }

    public static Specification<LockerOrder> statusIn(Collection<String> statuses) {
        return in("status", statuses);
    }

    public static Specification<LockerOrder> typeIn(Collection<String> types) {
        return in("type", types);
    }

    public static Specification<LockerOrder> paymentStatusIn(Collection<String> paymentStatuses) {
        return in("paymentStatus", paymentStatuses);
    }

    /// Giai đoạn lưu kho; IN_STORAGE gồm cả đơn luồng cũ chưa có giai đoạn (null).
    public static Specification<LockerOrder> storageStageIn(Collection<String> stages) {
        if (stages == null || stages.isEmpty()) {
            return null;
        }
        boolean withLegacy = stages.contains("IN_STORAGE");
        return (root, query, cb) -> withLegacy
                ? cb.or(root.get("storageStage").in(stages), cb.isNull(root.get("storageStage")))
                : root.get("storageStage").in(stages);
    }

    /// Lý do đơn nằm ở "Đồ lưu kho": đơn quá hạn đã dời vào kho (EXPIRED).
    public static final String STORAGE_OVERDUE = "OVERDUE";
    /// Lý do đơn nằm ở "Đồ lưu kho": kiện rơi đã niêm phong về hub, sự cố chưa đóng (F1-G27).
    public static final String STORAGE_DRONE_DROP = "DRONE_DROP";
    public static final Set<String> STORAGE_REASONS = Set.of(STORAGE_OVERDUE, STORAGE_DRONE_DROP);
    /// Sự cố đã xong việc ⇒ không còn nằm ở trang lưu kho dù kiện vẫn ghi "đã về hub".
    public static final Set<String> DROP_INCIDENT_DONE = Set.of("RESOLVED", "CLOSED");

    /// Kiện của sự cố rơi kiện đang ở hub (KTV đã xác nhận niêm phong về hub) và sự cố còn mở.
    public static boolean dropParcelAtHub(DroneParcelIncident incident) {
        return incident != null && "RETURNED_TO_HUB".equals(incident.getParcelStatus())
                && !DROP_INCIDENT_DONE.contains(incident.getStatus());
    }

    /// Đơn của trang "Đồ lưu kho" theo lý do (OR giữa các lý do); không có lý do nào ⇒ không lọc.
    public static Specification<LockerOrder> storageReasonIn(Collection<String> reasons) {
        Set<String> wanted = reasons == null ? Set.of() : reasons.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(v -> v.trim().toUpperCase(Locale.ROOT))
                .filter(STORAGE_REASONS::contains)
                .collect(Collectors.toSet());
        if (wanted.isEmpty()) {
            return null;
        }
        return (root, query, cb) -> {
            List<Predicate> any = new ArrayList<>();
            if (wanted.contains(STORAGE_OVERDUE)) {
                any.add(cb.equal(cb.upper(root.get("status")), "EXPIRED"));
            }
            if (wanted.contains(STORAGE_DRONE_DROP)) {
                Subquery<Long> atHub = query.subquery(Long.class);
                Root<DroneParcelIncident> incident = atHub.from(DroneParcelIncident.class);
                atHub.select(incident.get("orderId")).where(
                        cb.equal(incident.get("parcelStatus"), "RETURNED_TO_HUB"),
                        cb.not(incident.get("status").in(DROP_INCIDENT_DONE)));
                any.add(root.get("id").in(atHub));
            }
            return cb.or(any.toArray(Predicate[]::new));
        };
    }

    public static Specification<LockerOrder> createdBetween(LocalDateTime from, LocalDateTime toExclusive) {
        if (from == null && toExclusive == null) {
            return null;
        }
        return (root, query, cb) -> cb.and(
                from == null ? cb.conjunction() : cb.greaterThanOrEqualTo(root.get("createdAt"), from),
                toExclusive == null ? cb.conjunction() : cb.lessThan(root.get("createdAt"), toExclusive));
    }

    /// Đơn tạo HOẶC hoàn tất trong [from, toExclusive) — nguồn đếm đơn cho báo cáo doanh thu.
    public static Specification<LockerOrder> createdOrCompletedBetween(LocalDateTime from, LocalDateTime toExclusive) {
        return (root, query, cb) -> cb.or(
                cb.and(cb.greaterThanOrEqualTo(root.get("createdAt"), from), cb.lessThan(root.get("createdAt"), toExclusive)),
                cb.and(cb.greaterThanOrEqualTo(root.get("completedAt"), from), cb.lessThan(root.get("completedAt"), toExclusive)));
    }

    public static Specification<LockerOrder> user(Long userId) {
        return userId == null ? null : (root, query, cb) -> cb.equal(root.get("userId"), userId);
    }

    /// Đơn gửi tới tài khoản này: receiverUserId, đơn cũ chỉ có receiverId.
    public static Specification<LockerOrder> receiver(Long userId) {
        return userId == null ? null : (root, query, cb) -> cb.or(
                cb.equal(root.get("receiverUserId"), userId),
                cb.and(cb.isNull(root.get("receiverUserId")), cb.equal(root.get("receiverId"), userId)));
    }

    /// Đơn gắn với tủ: tủ gửi/nhận (lockerId) hoặc tủ đích drone.
    public static Specification<LockerOrder> lockerIn(Collection<Long> lockerIds) {
        if (lockerIds == null || lockerIds.isEmpty()) {
            return null;
        }
        return (root, query, cb) -> cb.or(root.get("lockerId").in(lockerIds), root.get("destinationLockerId").in(lockerIds));
    }

    /// Cửa hàng: storeId của đơn hoặc tủ thuộc cửa hàng (đơn SEND/RENTAL không lưu storeId).
    public static Specification<LockerOrder> store(Long storeId, Collection<Long> lockerIdsOfStore) {
        if (storeId == null) {
            return null;
        }
        return (root, query, cb) -> {
            List<Predicate> any = new ArrayList<>();
            any.add(cb.equal(root.get("storeId"), storeId));
            if (lockerIdsOfStore != null && !lockerIdsOfStore.isEmpty()) {
                any.add(root.get("lockerId").in(lockerIdsOfStore));
                any.add(root.get("destinationLockerId").in(lockerIdsOfStore));
            }
            return cb.or(any.toArray(Predicate[]::new));
        };
    }

    /// q: mã đơn, SĐT/tên người nhận (chứa, không phân biệt hoa thường), đúng id đơn,
    /// hoặc khách có đúng SĐT đó (`matchedUserId` do service tra user-service). Không tìm theo PIN.
    public static Specification<LockerOrder> keyword(String q, Long matchedUserId) {
        if (q == null || q.isBlank()) {
            return null;
        }
        String trimmed = q.trim();
        String pattern = "%" + trimmed.toLowerCase(Locale.ROOT) + "%";
        Long numericId = parseLong(trimmed);
        return (root, query, cb) -> {
            List<Predicate> any = new ArrayList<>();
            any.add(cb.like(cb.lower(root.get("orderCode")), pattern));
            any.add(cb.like(cb.lower(root.get("receiverPhone")), pattern));
            any.add(cb.like(cb.lower(root.get("receiverName")), pattern));
            if (numericId != null) {
                any.add(cb.equal(root.get("id"), numericId));
            }
            if (matchedUserId != null) {
                any.add(cb.equal(root.get("userId"), matchedUserId));
            }
            return cb.or(any.toArray(Predicate[]::new));
        };
    }

    @SafeVarargs
    public static Specification<LockerOrder> all(Specification<LockerOrder>... specs) {
        Specification<LockerOrder> result = (root, query, cb) -> cb.conjunction();
        for (Specification<LockerOrder> spec : specs) {
            if (spec != null) {
                result = result.and(spec);
            }
        }
        return result;
    }

    private static Specification<LockerOrder> in(String field, Collection<String> values) {
        List<String> normalized = values == null
                ? List.of()
                : values.stream()
                        .filter(v -> v != null && !v.isBlank())
                        .map(v -> v.trim().toUpperCase(Locale.ROOT))
                        .distinct()
                        .toList();
        if (normalized.isEmpty()) {
            return null;
        }
        return (root, query, cb) -> cb.upper(root.get(field)).in(normalized);
    }

    private static Long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
