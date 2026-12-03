package vn.rikkei.helpdesk.ticket;

import java.time.LocalDateTime;

/** Thông tin một yêu cầu hỗ trợ bị trễ cam kết thời gian xử lý (SLA). */
public record SlaBreachResponse(
        Long id,
        String subject,
        String priority,
        String status,
        LocalDateTime createdAt,
        long hoursOpen,
        long slaHours) {
}
