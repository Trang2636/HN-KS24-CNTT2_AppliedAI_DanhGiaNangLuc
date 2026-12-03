package vn.rikkei.helpdesk;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.helpdesk.ticket.Ticket;
import vn.rikkei.helpdesk.ticket.TicketRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TicketFeatureTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TicketRepository ticketRepository;

    @Test
    void b1_danhSachMoiNhatTruocVaTieBreakIdGiamDan() throws Exception {
        // Dữ liệu mẫu: id=4 (-2h), id=2 (-6h), id=1 (-30h), id=3 (-80h)
        mvc.perform(get("/api/tickets?status=&priority=&page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(4)))
                .andExpect(jsonPath("$.content[0].id").value(4))
                .andExpect(jsonPath("$.content[1].id").value(2))
                .andExpect(jsonPath("$.content[2].id").value(1))
                .andExpect(jsonPath("$.content[3].id").value(3));

        // Tạo 2 ticket cùng createdAt để kiểm tra bằng nhau thì id giảm dần
        LocalDateTime sameTime = LocalDateTime.now().plusMinutes(5).withNano(0);
        Ticket t1 = new Ticket();
        t1.setCustomerEmail("u1@example.com");
        t1.setSubject("Moi 1");
        t1.setBody("Noi dung 1");
        t1.setPriority("LOW");
        t1.setStatus("OPEN");
        t1.setCreatedAt(sameTime);
        t1 = ticketRepository.save(t1);

        Ticket t2 = new Ticket();
        t2.setCustomerEmail("u2@example.com");
        t2.setSubject("Moi 2");
        t2.setBody("Noi dung 2");
        t2.setPriority("LOW");
        t2.setStatus("OPEN");
        t2.setCreatedAt(sameTime);
        t2 = ticketRepository.save(t2);

        mvc.perform(get("/api/tickets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(t2.getId()))
                .andExpect(jsonPath("$.content[1].id").value(t1.getId()));
    }

    @Test
    void b2VaB3_chuyenTrangThaiHopLeVaResolvedAt() throws Exception {
        // B2: OPEN -> CLOSED bị chặn 409 INVALID_TRANSITION
        mvc.perform(patch("/api/tickets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_TRANSITION"));

        // B3: IN_PROGRESS -> RESOLVED ghi resolvedAt; mở lại -> null; đóng -> giữ resolvedAt
        mvc.perform(patch("/api/tickets/2/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedAt", notNullValue()));

        mvc.perform(patch("/api/tickets/2/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.resolvedAt", nullValue()));

        mvc.perform(patch("/api/tickets/2/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedAt", notNullValue()));

        mvc.perform(patch("/api/tickets/2/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.resolvedAt", notNullValue()));
    }

    @Test
    void assign_phanCongVaLoiNghiepVu() throws Exception {
        // OPEN -> IN_PROGRESS, lưu email chữ thường
        mvc.perform(post("/api/tickets/1/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"CS5@HelpDesk.VN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.assignee").value("cs5@helpdesk.vn"));

        // IN_PROGRESS -> giữ IN_PROGRESS, đổi người phụ trách
        mvc.perform(post("/api/tickets/1/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"CS9@HelpDesk.VN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.assignee").value("cs9@helpdesk.vn"));

        // RESOLVED -> 409 INVALID_STATE
        mvc.perform(post("/api/tickets/3/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"cs5@helpdesk.vn\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        // CLOSED -> 409 INVALID_STATE
        mvc.perform(patch("/api/tickets/3/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/tickets/3/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"cs5@helpdesk.vn\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        // Không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/tickets/9999/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"cs5@helpdesk.vn\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Email sai -> 400 VALIDATION_FAILED
        mvc.perform(post("/api/tickets/1/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"khong-phai-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
    }

    @Test
    void slaBreaches_dungTapTreThuTuVaTieBreak() throws Exception {
        // Dữ liệu mẫu: id=1 (HIGH, 30h > 24h => trễ 6h), id=2 (URGENT, 6h > 4h => trễ 2h)
        mvc.perform(get("/api/tickets/sla-breaches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].priority").value("HIGH"))
                .andExpect(jsonPath("$[0].slaHours").value(24))
                .andExpect(jsonPath("$[0].hoursOpen", greaterThan(24)))
                .andExpect(jsonPath("$[1].id").value(2))
                .andExpect(jsonPath("$[1].priority").value("URGENT"))
                .andExpect(jsonPath("$[1].slaHours").value(4));

        // Thêm 1 ticket HIGH mở 26h trước (trễ đúng 2h, bằng ticket id=2) -> id=2 đứng trước ticket mới theo id tăng dần
        Ticket tie = new Ticket();
        tie.setCustomerEmail("tie@example.com");
        tie.setSubject("Tie break SLA");
        tie.setBody("Noi dung tie break");
        tie.setPriority("HIGH");
        tie.setStatus("OPEN");
        tie.setCreatedAt(LocalDateTime.now().minusHours(26).minusMinutes(5));
        tie = ticketRepository.save(tie);

        mvc.perform(get("/api/tickets/sla-breaches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[1].id").value(2))
                .andExpect(jsonPath("$[2].id").value(tie.getId()));
    }

    @Test
    void stats_thongKeDuKhoa() throws Exception {
        mvc.perform(get("/api/tickets/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.byStatus.OPEN").value(2))
                .andExpect(jsonPath("$.byStatus.IN_PROGRESS").value(1))
                .andExpect(jsonPath("$.byStatus.RESOLVED").value(1))
                .andExpect(jsonPath("$.byStatus.CLOSED").value(0))
                .andExpect(jsonPath("$.byPriority.LOW").value(1))
                .andExpect(jsonPath("$.byPriority.MEDIUM").value(1))
                .andExpect(jsonPath("$.byPriority.HIGH").value(1))
                .andExpect(jsonPath("$.byPriority.URGENT").value(1));
    }
}
