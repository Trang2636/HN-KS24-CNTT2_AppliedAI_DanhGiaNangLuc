package vn.rikkei.helpdesk.ai;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Yêu cầu gợi ý phân loại và soạn nháp câu trả lời cho ticket. */
public record TriageRequest(
        @NotBlank(message = "subject là bắt buộc")
        @Size(max = 200, message = "subject tối đa 200 ký tự")
        String subject,

        @NotBlank(message = "body là bắt buộc")
        @Size(max = 4000, message = "body tối đa 4000 ký tự")
        String body) {
}
