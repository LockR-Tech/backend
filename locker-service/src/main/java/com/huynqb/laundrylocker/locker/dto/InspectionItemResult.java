package com.huynqb.laundrylocker.locker.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/// Kết quả một mục trong checklist kiểm tra định kỳ: PASS / FAIL / NA (không áp dụng), kèm ảnh minh chứng tuỳ chọn.
public record InspectionItemResult(
        @NotBlank @Size(max = 255) String label,
        @NotBlank String result,
        @Size(max = 1000) String note,
        List<String> photoUrls) {

    public InspectionItemResult(String label, String result, String note) {
        this(label, result, note, null);
    }
}
