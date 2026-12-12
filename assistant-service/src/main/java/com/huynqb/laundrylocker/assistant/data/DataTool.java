package com.huynqb.laundrylocker.assistant.data;

import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.ToolSpec;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Một công cụ chỉ-đọc của trợ lý (F4-G12): gọi đúng một API GET mà app/web của vai trò đó đang dùng.
/// `service` là tên Eureka; [#ORDER_CONTEXT] = dựng tài liệu "Đơn hàng của bạn" như khi hỏi về đơn.
/// `path` có thể chứa `{tham_số}` lấy từ tham số bắt buộc cùng tên; `fixedQuery` luôn gửi kèm.
record DataTool(String name, String role, String label, String description, String service, String path,
                Map<String, String> fixedQuery, List<Param> params) {

    static final String ORDER_CONTEXT = "local:order-context";

    /// Cấu hình nghiệp vụ: mỗi service giữ nhóm `app.settings.scope` của mình ⇒ service gọi tới chọn theo
    /// tham số `scope` (xem [#SETTINGS_SERVICES]).
    static final String SETTINGS_BY_SCOPE = "local:settings-by-scope";
    static final Map<String, String> SETTINGS_SERVICES = Map.of(
            "order", "order-service", "locker", "locker-service", "iot", "iot-service",
            "payment", "payment-service", "loyalty", "loyalty-service", "store", "store-service",
            "auth", "auth-service", "assistant", "assistant-service");
    static final String[] SETTINGS_SCOPES =
            {"order", "locker", "iot", "payment", "loyalty", "store", "auth", "assistant"};

    DataTool {
        fixedQuery = fixedQuery == null ? Map.of() : Map.copyOf(fixedQuery);
        params = params == null ? List.of() : List.copyOf(params);
    }

    /// `type`: string | integer | boolean. `inPath` = thay vào `{name}` trong đường dẫn (luôn bắt buộc).
    /// `min`/`max` (integer) chặn giá trị mô hình gửi; `values` là các giá trị hợp lệ (enum).
    record Param(String name, String type, String description, boolean required, boolean inPath,
                 List<String> values, Integer min, Integer max) {

        Param {
            values = values == null ? List.of() : List.copyOf(values);
        }

        static Param path(String name, String description) {
            return new Param(name, "integer", description, true, true, null, 1, null);
        }

        /// Đoạn đường dẫn chọn trong danh sách cố định (vd `/revenue/{view}` với view = daily | by-locker…).
        static Param view(String name, String description, String... values) {
            return new Param(name, "string", description, true, true, List.of(values), null, null);
        }

        /// Mã chữ-số nằm trong đường dẫn (vd mã giảm giá); chỉ nhận `[A-Za-z0-9_-]{1,40}`.
        static Param code(String name, String description) {
            return new Param(name, "string", description, true, true, null, null, null);
        }

        static Param id(String name, String description) {
            return new Param(name, "integer", description, false, false, null, 1, null);
        }

        static Param text(String name, String description) {
            return new Param(name, "string", description, false, false, null, null, null);
        }

        static Param flag(String name, String description) {
            return new Param(name, "boolean", description, false, false, null, null, null);
        }

        static Param choice(String name, String description, String... values) {
            return new Param(name, "string", description, false, false, List.of(values), null, null);
        }

        static Param requiredChoice(String name, String description, String... values) {
            return new Param(name, "string", description, true, false, List.of(values), null, null);
        }

        static Param number(String name, String description, int min, int max) {
            return new Param(name, "integer", description, false, false, null, min, max);
        }

        Map<String, Object> schema() {
            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("type", type);
            schema.put("description", description);
            if (!values.isEmpty()) {
                schema.put("enum", values);
            }
            if (min != null) {
                schema.put("minimum", min);
            }
            if (max != null) {
                schema.put("maximum", max);
            }
            return schema;
        }
    }

    ToolSpec spec() {
        Map<String, Map<String, Object>> properties = new LinkedHashMap<>();
        params.forEach(param -> properties.put(param.name(), param.schema()));
        List<String> required = params.stream().filter(param -> param.required() || param.inPath())
                .map(Param::name).toList();
        return new ToolSpec(name, label, description, properties, required);
    }
}
