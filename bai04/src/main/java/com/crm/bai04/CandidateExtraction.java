package com.crm.bai04;

import java.util.List;

/**
 * DTO (Java Record) dùng để nhận kết quả trích xuất CV từ LLM.
 *
 * Lý do chọn Integer thay vì int cho yearsExperience:
 *   - Khi LLM không tìm thấy thông tin kinh nghiệm trong CV,
 *     nó sẽ trả về JSON null cho trường này.
 *   - Kiểu primitive `int` không thể nhận giá trị null → BeanOutputConverter
 *     sẽ ném NullPointerException khi parse.
 *   - Kiểu `Integer` (wrapper) cho phép nhận null và do đó cho phép
 *     tầng Validation phân biệt được: "không có thông tin" khác "bằng 0".
 *
 * Flow: LLM → JSON → BeanOutputConverter → CandidateExtraction
 */
public record CandidateExtraction(
        String fullName,
        String phone,
        String email,
        List<String> skills,
        Integer yearsExperience
) {}
