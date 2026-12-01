package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.PageResponse;
import com.huynqb.laundrylocker.order.model.DroneLockerCommLog;
import com.huynqb.laundrylocker.order.repository.DroneLockerCommLogRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/// Nhật ký drone ↔ tủ gom theo mục đích (trang "Nhật ký giao tiếp IoT"): mỗi đơn, mỗi lượt thử nắp, mỗi lượt thử
/// servo là một nhóm; phân trang theo nhóm nên một nhóm không bị cắt sang trang khác.
///
/// Loại và nhóm suy từ bản ghi + phiên (`drone_delivery_sessions`), không thêm cột nên nhật ký cũ cũng được xếp
/// đúng. SQL viết chạy được trên cả Postgres và H2 (test).
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DroneCommLogGroupService {

    /// Số thông điệp tối đa trả về khi mở một nhóm.
    static final int MAX_LOGS_PER_GROUP = 500;

    private static final int MAX_ORDER_MATCHES = 200;

    /// ORDER: giao hàng theo đơn. LID_TEST: chế độ thử nắp trượt. SERVO_TEST: xoay thử servo. OTHER: còn lại.
    public enum Category { ORDER, LID_TEST, SERVO_TEST, OTHER }

    /// `order`: mã đơn (một phần) hoặc ID đơn. `status`: SUCCESS gồm cả PROCESSED, PENDING gồm cả PROCESSING,
    /// FAILED gồm cả ERROR và ABORTED.
    public record Filter(String order, String droneId, Long lockerId, String eventType, String status) {
    }

    public record Group(
            String key,
            Category category,
            Long orderId,
            String sessionId,
            String droneId,
            Long lockerId,
            Long compartmentId,
            Integer markerId,
            long messageCount,
            long errorCount,
            LocalDateTime firstAt,
            LocalDateTime lastAt,
            DroneLockerCommLog latest) {
    }

    /// Bản ghi thử nắp cũ không gắn phiên (drone hỏi ô đích, mã bị từ chối) chỉ nhận ra được qua lời ghi
    /// "Chế độ thử nắp…" của DroneLockerCommunicationService.
    private static final String BASE = """
            SELECT l.id AS id, l.timestamp AS ts, l.session_id AS session_id, l.drone_id AS drone_id,
                   l.locker_id AS locker_id, l.compartment_id AS compartment_id, l.marker_id AS marker_id,
                   COALESCE(l.order_id, NULLIF(s.order_id, 0)) AS order_id,
                   CASE WHEN COALESCE(l.processing_status, '') NOT IN ('IGNORED', 'SUCCESS', 'PROCESSED')
                             AND (COALESCE(l.error_code, '') <> ''
                                  OR l.processing_status IN ('REJECTED', 'FAILED', 'ERROR', 'ABORTED'))
                        THEN 1 ELSE 0 END AS is_error,
                   CASE WHEN l.event_type LIKE 'SERVO_TEST%' THEN 'SERVO_TEST'
                        WHEN COALESCE(l.order_id, NULLIF(s.order_id, 0)) IS NOT NULL THEN 'ORDER'
                        WHEN s.mode = 'LID_TEST' OR l.session_id LIKE 'LIDTEST-%' OR l.event_type LIKE 'LID_TEST%'
                             OR l.error_message LIKE 'Chế độ thử nắp%' THEN 'LID_TEST'
                        ELSE 'OTHER' END AS category
            FROM order_schema.drone_locker_comm_logs l
            LEFT JOIN order_schema.drone_delivery_sessions s ON s.session_id = l.session_id
            WHERE 1 = 1""";

    /// Khoá nhóm: `O<đơn>`, `S<phiên>`, `L<bản ghi>` (không thuộc phiên nào). Bản ghi thử nắp không có phiên (drone hỏi
    /// ô đích ngay trước khi phiên mở) gắn vào phiên thử gần nhất của chính drone đó.
    private static final String KEYED_PREFIX = """
            SELECT b.*, CASE
                WHEN b.category = 'ORDER' THEN CONCAT('O', b.order_id)
                WHEN b.session_id IS NOT NULL THEN CONCAT('S', b.session_id)
                WHEN b.category = 'LID_TEST' THEN COALESCE(
                    (SELECT CONCAT('S', n.session_id) FROM order_schema.drone_delivery_sessions n
                     WHERE n.mode = 'LID_TEST' AND n.drone_id = b.drone_id
                       AND n.created_at BETWEEN b.ts - INTERVAL '90' SECOND AND b.ts + INTERVAL '60' SECOND
                     ORDER BY n.created_at DESC LIMIT 1),
                    CONCAT('L', b.id))
                ELSE CONCAT('L', b.id) END AS group_key
            FROM (""";

    private final DroneLockerCommLogRepository logRepository;

    @PersistenceContext
    private EntityManager entityManager;

    /// Các nhóm của một mục đích, nhóm có thông điệp mới nhất đứng trước.
    public PageResponse<Group> groups(Category category, Filter filter, int page, int size) {
        int pageIndex = Math.max(0, page);
        int pageSize = Math.max(1, Math.min(size, 100));
        Sql sql = keyed(filter).with("category", category.name());

        long total = longOf(sql.query("SELECT COUNT(DISTINCT g.group_key) FROM (" + sql.text
                + ") g WHERE g.category = :category").getSingleResult());
        if (total == 0) {
            return new PageResponse<>(List.of(), pageIndex, pageSize, 0, 0);
        }
        List<Object[]> rows = rows(sql.query("SELECT g.group_key, MIN(g.ts), MAX(g.ts), COUNT(*), SUM(g.is_error), "
                        + "MAX(g.order_id), MAX(g.session_id), MAX(g.drone_id), MAX(g.locker_id), MAX(g.compartment_id), "
                        + "MAX(g.marker_id) FROM (" + sql.text + ") g WHERE g.category = :category "
                        + "GROUP BY g.group_key ORDER BY MAX(g.ts) DESC, MAX(g.id) DESC")
                .setFirstResult(pageIndex * pageSize)
                .setMaxResults(pageSize));
        Map<String, DroneLockerCommLog> latest = latestByKey(sql, rows.stream().map(row -> (String) row[0]).toList());
        List<Group> content = rows.stream().map(row -> new Group(
                (String) row[0], category, longOf(row[5]), (String) row[6], (String) row[7], longOf(row[8]),
                longOf(row[9]), row[10] == null ? null : ((Number) row[10]).intValue(),
                longOf(row[3]), longOf(row[4]), timeOf(row[1]), timeOf(row[2]), latest.get((String) row[0]))).toList();
        return new PageResponse<>(content, pageIndex, pageSize, total, (int) Math.ceil((double) total / pageSize));
    }

    /// Số nhóm của từng mục đích (nhãn tab).
    public Map<Category, Long> counts(Filter filter) {
        Sql sql = keyed(filter);
        Map<Category, Long> counts = new EnumMap<>(Category.class);
        for (Category category : Category.values()) {
            counts.put(category, 0L);
        }
        for (Object[] row : rows(sql.query("SELECT g.category, COUNT(DISTINCT g.group_key) FROM (" + sql.text
                + ") g GROUP BY g.category"))) {
            counts.put(Category.valueOf((String) row[0]), longOf(row[1]));
        }
        return counts;
    }

    /// Thông điệp của một nhóm, mới nhất trước.
    public List<DroneLockerCommLog> logs(String key, Filter filter) {
        Sql sql = keyed(filter).with("key", key);
        List<?> ids = sql.query("SELECT g.id FROM (" + sql.text
                        + ") g WHERE g.group_key = :key ORDER BY g.ts DESC, g.id DESC")
                .setMaxResults(MAX_LOGS_PER_GROUP)
                .getResultList();
        List<Long> ordered = ids.stream().map(DroneCommLogGroupService::longOf).toList();
        Map<Long, DroneLockerCommLog> byId = byId(ordered);
        return ordered.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    private Map<String, DroneLockerCommLog> latestByKey(Sql sql, List<String> keys) {
        sql.with("keys", keys);
        Map<String, Long> idByKey = new HashMap<>();
        for (Object[] row : rows(sql.query("SELECT r.group_key, r.id FROM (SELECT g.group_key, g.id, ROW_NUMBER() OVER "
                + "(PARTITION BY g.group_key ORDER BY g.ts DESC, g.id DESC) AS rn FROM (" + sql.text
                + ") g WHERE g.category = :category AND g.group_key IN (:keys)) r WHERE r.rn = 1"))) {
            idByKey.put((String) row[0], longOf(row[1]));
        }
        Map<Long, DroneLockerCommLog> byId = byId(List.copyOf(idByKey.values()));
        Map<String, DroneLockerCommLog> latest = new HashMap<>();
        idByKey.forEach((key, id) -> latest.put(key, byId.get(id)));
        return latest;
    }

    private Map<Long, DroneLockerCommLog> byId(List<Long> ids) {
        return ids.isEmpty() ? Map.of() : logRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(DroneLockerCommLog::getId, Function.identity()));
    }

    private Sql keyed(Filter filter) {
        Map<String, Object> params = new LinkedHashMap<>();
        StringBuilder where = new StringBuilder();
        if (StringUtils.hasText(filter.order())) {
            where.append(" AND COALESCE(l.order_id, NULLIF(s.order_id, 0)) IN (:orderIds)");
            params.put("orderIds", matchingOrders(filter.order().trim()));
        }
        if (StringUtils.hasText(filter.droneId())) {
            where.append(" AND UPPER(l.drone_id) LIKE :drone ESCAPE '!'");
            params.put("drone", contains(filter.droneId()));
        }
        if (filter.lockerId() != null) {
            where.append(" AND l.locker_id = :lockerId");
            params.put("lockerId", filter.lockerId());
        }
        if (StringUtils.hasText(filter.eventType())) {
            where.append(" AND l.event_type = :eventType");
            params.put("eventType", filter.eventType().trim());
        }
        if (StringUtils.hasText(filter.status())) {
            where.append(" AND l.processing_status IN (:statuses)");
            params.put("statuses", statuses(filter.status()));
        }
        return new Sql(KEYED_PREFIX + BASE + where + ") b", params);
    }

    /// Đơn theo mã (một phần, không phân biệt hoa thường), hoặc theo ID khi chỉ gồm chữ số.
    private List<Long> matchingOrders(String text) {
        List<Long> ids = new ArrayList<>(entityManager.createQuery(
                        "SELECT o.id FROM LockerOrder o WHERE UPPER(o.orderCode) LIKE :code ESCAPE '!' ORDER BY o.id DESC",
                        Long.class)
                .setParameter("code", contains(text))
                .setMaxResults(MAX_ORDER_MATCHES)
                .getResultList());
        if (text.matches("\\d{1,18}")) {
            ids.add(Long.parseLong(text));
        }
        return ids.isEmpty() ? List.of(-1L) : ids;
    }

    private static String contains(String text) {
        String escaped = text.trim().toUpperCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + escaped + "%";
    }

    private static List<String> statuses(String status) {
        String value = status.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "SUCCESS", "PROCESSED" -> List.of("SUCCESS", "PROCESSED");
            case "PENDING", "PROCESSING" -> List.of("PENDING", "PROCESSING");
            case "FAILED", "ERROR", "ABORTED" -> List.of("FAILED", "ERROR", "ABORTED");
            default -> List.of(value);
        };
    }

    @SuppressWarnings("unchecked")
    private static List<Object[]> rows(Query query) {
        return query.getResultList();
    }

    private static Long longOf(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static LocalDateTime timeOf(Object value) {
        return value instanceof Timestamp timestamp ? timestamp.toLocalDateTime() : (LocalDateTime) value;
    }

    private final class Sql {
        private final String text;
        private final Map<String, Object> params;

        private Sql(String text, Map<String, Object> params) {
            this.text = text;
            this.params = params;
        }

        private Sql with(String name, Object value) {
            params.put(name, value);
            return this;
        }

        /// Chỉ gắn những tham số câu này dùng tới (Hibernate báo lỗi khi gắn thừa).
        private Query query(String sql) {
            Query query = entityManager.createNativeQuery(sql);
            params.forEach((name, value) -> {
                if (sql.contains(":" + name)) {
                    query.setParameter(name, value);
                }
            });
            return query;
        }
    }
}
