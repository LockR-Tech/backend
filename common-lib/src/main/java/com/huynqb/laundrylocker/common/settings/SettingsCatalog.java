package com.huynqb.laundrylocker.common.settings;

import java.util.List;
import java.util.Map;

/// Mỗi service khai báo đúng một catalog các quy tắc nghiệp vụ nó sở hữu (một `@Component`).
public interface SettingsCatalog {

    List<SettingDefinition> definitions();

    /// Quy tắc đổi theo khi quy tắc `key` vừa đổi sang `value` (dạng chuẩn, vd. `"true"`): key → giá trị mới.
    /// Ghi cùng lần lưu, có nhật ký như admin tự sửa. Key admin gửi kèm trong cùng lần lưu thì giữ giá trị admin
    /// gửi (vd. "Tắt hết giả lập" tắt cả hai cờ cùng lúc). Mặc định không ràng buộc gì.
    default Map<String, String> linkedChanges(String key, String value) {
        return Map.of();
    }
}
