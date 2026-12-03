package vn.rikkei.helpdesk.ticket;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.helpdesk.common.BadRequestException;
import vn.rikkei.helpdesk.common.BusinessException;
import vn.rikkei.helpdesk.common.PageResponse;
import vn.rikkei.helpdesk.common.ResourceNotFoundException;

@Service
@Transactional
public class TicketService {

    /** Các bước chuyển trạng thái được phép. */
    static final Map<String, List<String>> CHUYEN = Map.of(
            "OPEN", List.of("IN_PROGRESS"),
            "IN_PROGRESS", List.of("RESOLVED"),
            "RESOLVED", List.of("CLOSED", "IN_PROGRESS"),
            "CLOSED", List.of());

    /** Số giờ SLA tối đa theo mức ưu tiên. */
    static final Map<String, Long> SLA_HOURS = Map.of(
            "URGENT", 4L,
            "HIGH", 24L,
            "MEDIUM", 72L,
            "LOW", 168L);

    private final TicketRepository ticketRepository;

    public TicketService(TicketRepository ticketRepository) {
        this.ticketRepository = ticketRepository;
    }

    @Transactional(readOnly = true)
    public PageResponse<TicketResponse> search(String status, String priority, int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new BadRequestException("page phải >= 0, size từ 1 đến 50");
        }
        String normalizedStatus = (status == null || status.isBlank()) ? null : status.trim().toUpperCase(Locale.ROOT);
        String normalizedPriority = (priority == null || priority.isBlank()) ? null : priority.trim().toUpperCase(Locale.ROOT);
        PageRequest p = PageRequest.of(page, size, Sort.by("createdAt").descending().and(Sort.by("id").descending()));
        return PageResponse.from(ticketRepository.search(normalizedStatus, normalizedPriority, p).map(TicketResponse::from));
    }

    @Transactional(readOnly = true)
    public TicketResponse getById(Long id) {
        return TicketResponse.from(tim(id));
    }

    public TicketResponse create(CreateTicketRequest req) {
        Ticket t = new Ticket();
        t.setCustomerEmail(req.customerEmail().trim().toLowerCase(Locale.ROOT));
        t.setSubject(req.subject().trim());
        t.setBody(req.body().trim());
        t.setPriority(req.priority() == null ? "MEDIUM" : req.priority());
        t.setStatus("OPEN");
        t.setCreatedAt(LocalDateTime.now().withNano(0));
        return TicketResponse.from(ticketRepository.save(t));
    }

    public TicketResponse changeStatus(Long id, String moi) {
        Ticket t = tim(id);
        if (!CHUYEN.get(t.getStatus()).contains(moi)) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_TRANSITION",
                    "Không chuyển được từ " + t.getStatus() + " sang " + moi);
        }
        t.setStatus(moi);
        if (moi.equals("RESOLVED")) {
            t.setResolvedAt(LocalDateTime.now().withNano(0));
        }
        if (moi.equals("IN_PROGRESS")) {
            t.setResolvedAt(null);
        }
        return TicketResponse.from(t);
    }

    /** Phân công nhân viên xử lý yêu cầu đang OPEN hoặc IN_PROGRESS. */
    public TicketResponse assign(Long id, String assignee) {
        Ticket t = tim(id);
        if (!"OPEN".equals(t.getStatus()) && !"IN_PROGRESS".equals(t.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_STATE",
                    "Không thể phân công yêu cầu ở trạng thái " + t.getStatus());
        }
        if ("OPEN".equals(t.getStatus())) {
            t.setStatus("IN_PROGRESS");
        }
        t.setAssignee(assignee.trim().toLowerCase(Locale.ROOT));
        return TicketResponse.from(t);
    }

    /** Liệt kê các yêu cầu đang mở vượt quá SLA, sắp xếp theo mức trễ giảm dần rồi id tăng dần. */
    @Transactional(readOnly = true)
    public List<SlaBreachResponse> getSlaBreaches() {
        LocalDateTime now = LocalDateTime.now();
        return ticketRepository.findByStatusIn(List.of("OPEN", "IN_PROGRESS")).stream()
                .map(t -> toSlaBreachIfExceeded(t, now))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingLong((SlaBreachResponse r) -> r.hoursOpen() - r.slaHours())
                        .reversed()
                        .thenComparingLong(SlaBreachResponse::id))
                .toList();
    }

    /** Thống kê tổng số yêu cầu và phân bố theo status, priority. */
    @Transactional(readOnly = true)
    public TicketStatsResponse getStats() {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        byStatus.put("OPEN", 0L);
        byStatus.put("IN_PROGRESS", 0L);
        byStatus.put("RESOLVED", 0L);
        byStatus.put("CLOSED", 0L);

        Map<String, Long> byPriority = new LinkedHashMap<>();
        byPriority.put("LOW", 0L);
        byPriority.put("MEDIUM", 0L);
        byPriority.put("HIGH", 0L);
        byPriority.put("URGENT", 0L);

        List<Ticket> all = ticketRepository.findAll();
        for (Ticket t : all) {
            if (t.getStatus() != null) {
                byStatus.computeIfPresent(t.getStatus(), (k, v) -> v + 1);
            }
            if (t.getPriority() != null) {
                byPriority.computeIfPresent(t.getPriority(), (k, v) -> v + 1);
            }
        }
        return new TicketStatsResponse(all.size(), byStatus, byPriority);
    }

    private SlaBreachResponse toSlaBreachIfExceeded(Ticket t, LocalDateTime now) {
        Long sla = SLA_HOURS.get(t.getPriority());
        if (sla == null || t.getCreatedAt() == null) {
            return null;
        }
        long hoursOpen = Math.max(0L, Duration.between(t.getCreatedAt(), now).toHours());
        if (hoursOpen <= sla) {
            return null;
        }
        return new SlaBreachResponse(
                t.getId(), t.getSubject(), t.getPriority(), t.getStatus(),
                t.getCreatedAt(), hoursOpen, sla);
    }

    Ticket tim(Long id) {
        return ticketRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy yêu cầu hỗ trợ id=" + id));
    }
}
