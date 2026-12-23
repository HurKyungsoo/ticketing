package com.portfolio.ticket;

import com.portfolio.ticket.domain.AuthProvider;
import com.portfolio.ticket.domain.Member;
import com.portfolio.ticket.domain.MemberRole;
import com.portfolio.ticket.mapper.SeatMapper;
import com.portfolio.ticket.mapper.dto.CancelStatsRow;
import com.portfolio.ticket.mapper.dto.ReservationFunnelRow;
import com.portfolio.ticket.mapper.dto.SalesStatRow;
import com.portfolio.ticket.security.CustomUserDetails;
import com.portfolio.ticket.service.AdminStatsService;
import com.portfolio.ticket.service.AdminStatsService.SourceStatus;
import com.portfolio.ticket.service.AdminStatsService.SyncHealth;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 대시보드 집계. 취소하면 좌석 연결이 끊기므로(Seat.release) 좌석을 거쳐 세면
 * 취소 건이 빠진다 — 취소율이 항상 0% 로 나오던 문제의 회귀 테스트.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminDashboardStatsTest {

    /** 다른 테스트가 남긴 예매와 섞이지 않는 날짜. */
    private static final LocalDate DAY = LocalDate.of(2031, 3, 1);

    @Autowired SeatMapper seatMapper;
    @Autowired AdminStatsService adminStatsService;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        jdbc.update("insert into performance(external_id, source_type, title, base_price, total_seat_count) "
                + "values ('DASH-1', 'SEED', '대시보드 테스트', 10000, 3)");
        Long performanceId = jdbc.queryForObject("select id from performance where external_id = 'DASH-1'", Long.class);
        jdbc.update("insert into performance_schedule(performance_id, show_at, total_seats, remaining_seats, version) "
                + "values (?, '2031-04-01 19:00:00', 3, 1, 0)", performanceId);
        Long scheduleId = jdbc.queryForObject(
                "select id from performance_schedule where performance_id = ?", Long.class, performanceId);

        Long confirmed = reservation(scheduleId, "DASH-OK", "CONFIRMED", 20000);
        reservation(scheduleId, "DASH-CANCEL", "CANCELED", 10000);

        seat(scheduleId, 1, confirmed, "SOLD");
        seat(scheduleId, 2, confirmed, "SOLD");
        seat(scheduleId, 3, null, "AVAILABLE");
    }

    @Test
    @DisplayName("취소된 예매도 취소율에 잡힌다")
    void cancelStatsCountCanceledReservations() {
        CancelStatsRow stats = seatMapper.selectCancelStats(DAY, DAY, null);

        assertThat(stats.getConfirmedCount()).isEqualTo(1);
        assertThat(stats.getCanceledCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("매출은 확정된 예매의 좌석만 더한다")
    void salesCountOnlySoldSeats() {
        List<SalesStatRow> sales = seatMapper.selectDailySales(DAY, DAY, null);

        assertThat(sales).hasSize(1);
        assertThat(sales.get(0).getTicketCount()).isEqualTo(2);
        assertThat(sales.get(0).getTotalAmount()).isEqualTo(20000);
        assertThat(seatMapper.selectTopPerformances(DAY, DAY, 5)).hasSize(1);
        assertThat(seatMapper.selectSalesByGrade(DAY, DAY, null)).hasSize(1);
    }

    @Test
    @DisplayName("예매 흐름은 결제 전 취소와 결제 후 취소를 나누고, 결제 중인 예매는 비율에서 뺀다")
    void funnelSplitsByPayment() {
        Long scheduleId = jdbc.queryForObject(
                "select schedule_id from reservation where reservation_no = 'DASH-OK'", Long.class);
        reservation(scheduleId, "DASH-EXPIRED", "EXPIRED", 10000);
        reservation(scheduleId, "DASH-PENDING", "PENDING", 10000);
        reservation(scheduleId, "DASH-EARLY", "CANCELED", 10000);
        jdbc.update("update reservation set confirmed_at = null "
                + "where reservation_no in ('DASH-EXPIRED', 'DASH-PENDING', 'DASH-EARLY')");

        ReservationFunnelRow funnel = adminStatsService.reservationFunnel(DAY, DAY);

        assertThat(funnel.getAttempts()).isEqualTo(5);
        assertThat(funnel.getConfirmed()).isEqualTo(1);
        assertThat(funnel.getCanceledAfterPayment()).isEqualTo(1);
        assertThat(funnel.getCanceledBeforePayment()).isEqualTo(1);
        assertThat(funnel.getExpired()).isEqualTo(1);
        assertThat(funnel.getPending()).isEqualTo(1);
        assertThat(funnel.getPaidRate()).isEqualTo(50.0);
    }

    @Test
    @DisplayName("예매가 없는 기간도 0 으로 나온다")
    void funnelOfEmptyRange() {
        ReservationFunnelRow funnel = adminStatsService.reservationFunnel(DAY.plusYears(1), DAY.plusYears(1));

        assertThat(funnel.getAttempts()).isZero();
        assertThat(funnel.getPaidRate()).isZero();
    }

    @Test
    @DisplayName("가입 추이는 빈 날을 0 으로 채우고 관리자는 세지 않는다")
    void signupTrendFillsGaps() {
        member("dash-k", "KAKAO", "USER", "2031-03-01 10:00:00");
        member("dash-l", "LOCAL", "USER", "2031-03-03 10:00:00");
        member("dash-a", "LOCAL", "ADMIN", "2031-03-03 10:00:00");

        AdminStatsService.SignupTrend trend = adminStatsService.signupTrend(DAY, DAY.plusDays(2));

        assertThat(trend.dates()).hasSize(3);
        assertThat(trend.counts().get(AuthProvider.KAKAO)).containsExactly(1L, 0L, 0L);
        assertThat(trend.counts().get(AuthProvider.LOCAL)).containsExactly(0L, 0L, 1L);
        assertThat(trend.total()).isEqualTo(2);
    }

    @Test
    @DisplayName("이틀 넘게 못 받은 소스는 확인 필요로 나온다")
    void sourceStatusByAge() {
        jdbc.update("delete from sync_state");
        jdbc.update("insert into sync_state(source_type, last_synced_on) values ('KOPIS', '2031-02-28')");
        jdbc.update("insert into sync_state(source_type, last_synced_on) values ('CULTURE', '2031-02-27')");

        assertThat(adminStatsService.sourceStatuses(DAY)).extracting(SourceStatus::health)
                .containsExactly(SyncHealth.OK, SyncHealth.STALE, SyncHealth.UNKNOWN);
    }

    @Test
    @DisplayName("관리자는 대시보드를 열 수 있고 일반 회원은 막힌다")
    void dashboardAccess() throws Exception {
        mockMvc.perform(get("/admin/dashboard").param("from", DAY.toString()).param("to", DAY.toString())
                .with(user(login(MemberRole.ADMIN)))).andExpect(status().isOk());
        mockMvc.perform(get("/admin/dashboard").with(user(login(MemberRole.USER)))).andExpect(status().isForbidden());
    }

    private void member(String loginId, String provider, String role, String createdAt) {
        jdbc.update("insert into member(login_id, password, nickname, auth_provider, role, created_at) "
                + "values (?, 'x', '테스트', ?, ?, ?)", loginId, provider, role, createdAt);
    }

    /** 헤더가 principal.nickname 을 읽으므로 기본 User 가 아니라 실제 로그인 객체를 쓴다. */
    private CustomUserDetails login(MemberRole role) {
        return new CustomUserDetails(Member.builder()
                .id(1L)
                .loginId("dash-" + role.name())
                .password("{noop}pw")
                .nickname("테스트")
                .role(role)
                .createdAt(LocalDateTime.now())
                .build());
    }

    private Long reservation(Long scheduleId, String no, String status, int amount) {
        jdbc.update("insert into reservation(reservation_no, member_id, schedule_id, status, amount, created_at, "
                + "hold_expires_at, confirmed_at) values (?, 1, ?, ?, ?, '2031-03-01 12:00:00', "
                + "'2031-03-01 12:05:00', '2031-03-01 12:01:00')", no, scheduleId, status, amount);
        return jdbc.queryForObject("select id from reservation where reservation_no = ?", Long.class, no);
    }

    private void seat(Long scheduleId, int seatNo, Long reservationId, String status) {
        jdbc.update("insert into seat(schedule_id, section, row_no, seat_no, grade, price, status, aisle_after, "
                + "reservation_id, version) values (?, '1층', 1, ?, 'A', 10000, ?, false, ?, 0)",
                scheduleId, seatNo, status, reservationId);
    }
}
