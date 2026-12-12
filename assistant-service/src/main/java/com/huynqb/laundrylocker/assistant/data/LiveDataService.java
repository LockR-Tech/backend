package com.huynqb.laundrylocker.assistant.data;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.huynqb.laundrylocker.assistant.data.DataTool.Param;
import com.huynqb.laundrylocker.assistant.data.ServiceCaller.ServiceCallException;
import com.huynqb.laundrylocker.assistant.orders.OrderContextService;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.LiveData;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.ToolOutput;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.ToolSpec;
import com.huynqb.laundrylocker.assistant.settings.AssistantRules;
import com.huynqb.laundrylocker.common.util.BusinessTime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/// Bộ công cụ tra dữ liệu cho một câu hỏi (F4-G12). Mỗi lời gọi đi thẳng tới service nội bộ với
/// `X-User-Id` = người hỏi (gateway đã kiểm JWT) và `X-User-Roles` = **chỉ vai trò đang dùng**, nên
/// service trả đúng dữ liệu màn hình của vai trò đó trả — không rộng hơn khi tài khoản kiêm nhiều vai trò.
/// Tham số mô hình gửi được kiểm kiểu, giới hạn và giá trị hợp lệ trước khi ghép vào URL.
@Slf4j
@Service
public class LiveDataService {

    static final int MAX_ITEMS = 30;
    static final int MAX_CHARS = 14_000;
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_TEXT_PARAM = 100;
    private static final Pattern PATH_TEXT = Pattern.compile("[A-Za-z0-9_-]{1,40}");

    private final ServiceCaller caller;
    private final OrderContextService orders;
    private final AssistantRules rules;
    private final DataResultFormatter formatter;

    @Autowired
    public LiveDataService(ServiceCaller caller, OrderContextService orders, AssistantRules rules,
                           ObjectMapper objectMapper) {
        this(caller, orders, rules, objectMapper, ZoneId.systemDefault());
    }

    LiveDataService(ServiceCaller caller, OrderContextService orders, AssistantRules rules,
                    ObjectMapper objectMapper, ZoneId storageZone) {
        this.caller = caller;
        this.orders = orders;
        this.rules = rules;
        this.formatter = new DataResultFormatter(
                objectMapper, storageZone, BusinessTime.DEFAULT_BUSINESS_ZONE, MAX_ITEMS, MAX_CHARS);
    }

    /// Rỗng khi vai trò không có công cụ nào (hoặc không rõ vai trò).
    public Optional<LiveData> forAsker(long userId, Long accountId, String role) {
        List<DataTool> tools = DataToolCatalog.forRole(role);
        if (tools.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new AskerTools(userId, accountId, role, tools, rules.liveDataMaxRounds()));
    }

    private final class AskerTools implements LiveData {

        private final long userId;
        private final Long accountId;
        private final String role;
        private final Map<String, DataTool> tools = new LinkedHashMap<>();
        private final int maxRounds;

        AskerTools(long userId, Long accountId, String role, List<DataTool> tools, int maxRounds) {
            this.userId = userId;
            this.accountId = accountId;
            this.role = role;
            tools.forEach(tool -> this.tools.put(tool.name(), tool));
            this.maxRounds = maxRounds;
        }

        @Override
        public List<ToolSpec> tools() {
            return tools.values().stream().map(DataTool::spec).toList();
        }

        @Override
        public int maxRounds() {
            return maxRounds;
        }

        @Override
        public ToolOutput call(String name, Map<String, Object> input) {
            DataTool tool = tools.get(name);
            if (tool == null) {
                return ToolOutput.error("Vai trò hiện tại không có công cụ " + name + ".");
            }
            try {
                if (DataTool.ORDER_CONTEXT.equals(tool.service())) {
                    return orderContext(input);
                }
                Request request = request(tool, input);
                String service = DataTool.SETTINGS_BY_SCOPE.equals(tool.service())
                        ? DataTool.SETTINGS_SERVICES.get(String.valueOf(input.get("scope")))
                        : tool.service();
                String body = caller.get(service, request.path(), request.query(), headers());
                log.info("Assistant tool {} ({}) answered for user {}", name, role, userId);
                return ToolOutput.ok(formatter.format(body));
            } catch (InvalidInput ex) {
                return ToolOutput.error(ex.getMessage());
            } catch (ServiceCallException ex) {
                log.warn("Assistant tool {} ({}) failed: HTTP {}", name, role, ex.status());
                return ToolOutput.error(failure(ex));
            } catch (RuntimeException ex) {
                log.warn("Assistant tool {} ({}) failed: {}", name, role, ex.toString());
                return ToolOutput.error("Chưa tra được dữ liệu này lúc này.");
            }
        }

        private ToolOutput orderContext(Map<String, Object> input) {
            Object question = input.get("question");
            return orders.load(userId, question == null ? "" : question.toString())
                    .map(document -> ToolOutput.ok(document.title() + " — " + document.context() + "\n\n"
                            + document.content()))
                    .orElseGet(() -> ToolOutput.error("Chưa tải được danh sách đơn lúc này."));
        }

        private Map<String, String> headers() {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-User-Id", String.valueOf(userId));
            headers.put("X-User-Roles", role);
            if (accountId != null) {
                headers.put("X-Account-Id", String.valueOf(accountId));
            }
            return headers;
        }
    }

    record Request(String path, MultiValueMap<String, String> query) {
    }

    /// Ghép đường dẫn và query từ tham số mô hình gửi; tham số lạ bị bỏ qua.
    static Request request(DataTool tool, Map<String, Object> input) {
        String path = tool.path();
        MultiValueMap<String, String> query = new LinkedMultiValueMap<>();
        tool.fixedQuery().forEach(query::add);
        for (Param param : tool.params()) {
            String value = value(param, input.get(param.name()));
            if (value == null) {
                if (param.inPath() || param.required()) {
                    throw new InvalidInput("Thiếu tham số " + param.name() + ".");
                }
                if (param.name().equals("size")) {
                    query.add("size", String.valueOf(DEFAULT_PAGE_SIZE));
                }
                continue;
            }
            if (param.inPath()) {
                path = path.replace("{" + param.name() + "}", value);
            } else {
                query.add(param.name(), value);
            }
        }
        return new Request(path, query);
    }

    private static String value(Param param, Object raw) {
        if (raw == null || (raw instanceof String text && text.isBlank())) {
            return null;
        }
        return switch (param.type()) {
            case "integer" -> {
                long number;
                try {
                    number = raw instanceof Number n ? n.longValue() : Long.parseLong(raw.toString().trim());
                } catch (NumberFormatException ex) {
                    throw new InvalidInput("Tham số " + param.name() + " phải là số nguyên.");
                }
                if (param.min() != null && number < param.min()) {
                    number = param.min();
                }
                if (param.max() != null && number > param.max()) {
                    number = param.max();
                }
                yield String.valueOf(number);
            }
            case "boolean" -> {
                String text = raw.toString().trim().toLowerCase();
                if (!text.equals("true") && !text.equals("false")) {
                    throw new InvalidInput("Tham số " + param.name() + " phải là true hoặc false.");
                }
                yield text;
            }
            default -> {
                String text = raw.toString().trim();
                if (text.length() > MAX_TEXT_PARAM) {
                    text = text.substring(0, MAX_TEXT_PARAM);
                }
                if (!param.values().isEmpty() && !param.values().contains(text)) {
                    throw new InvalidInput("Tham số " + param.name() + " chỉ nhận: "
                            + String.join(", ", param.values()) + ".");
                }
                // Chữ trong đường dẫn: không cho "/", "..", "?"… lọt sang API khác của cùng service.
                if (param.inPath() && param.values().isEmpty() && !PATH_TEXT.matcher(text).matches()) {
                    throw new InvalidInput("Tham số " + param.name() + " chỉ gồm chữ, số, '-' hoặc '_'.");
                }
                yield text;
            }
        };
    }

    private String failure(ServiceCallException ex) {
        String message = formatter.errorMessage(ex.body());
        return switch (ex.status()) {
            case 401, 403 -> "Vai trò hiện tại không được xem dữ liệu này.";
            case 404 -> "Không tìm thấy dữ liệu được hỏi" + (message == null ? "." : ": " + message);
            case 400 -> "Tham số không hợp lệ" + (message == null ? "." : ": " + message);
            default -> "Chưa tra được dữ liệu này lúc này.";
        };
    }

    static final class InvalidInput extends RuntimeException {
        InvalidInput(String message) {
            super(message);
        }
    }
}
