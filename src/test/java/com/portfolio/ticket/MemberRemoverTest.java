package com.portfolio.ticket;

import com.portfolio.ticket.service.MemberRemover;
import com.portfolio.ticket.service.NotFoundException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class MemberRemoverTest {

    @Autowired MemberRemover memberRemover;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entityManager;

    private Long target;
    private Long other;
    private Long performanceId;
    private Long scheduleId;

    @BeforeEach
    void setUp() {
        target = member("remove-target", "USER");
        other = member("remove-other", "USER");
        jdbc.update("insert into performance(external_id, source_type, title, base_price, total_seat_count) "
                + "values ('REMOVE-1', 'SEED', '회원 삭제 테스트', 10000, 10)");
        performanceId = jdbc.queryForObject("select id from performance where external_id = 'REMOVE-1'", Long.class);
        jdbc.update("insert into performance_schedule(performance_id, show_at, total_seats, remaining_seats, version) "
                + "values (?, '2031-04-01 19:00:00', 10, 7, 0)", performanceId);
        scheduleId = jdbc.queryForObject(
                "select id from performance_schedule where performance_id = ?", Long.class, performanceId);
    }

    @Test
    void 회원의_기록을_모두_지우고_좌석을_푼다() {
        Long mine = reservation(target, "RM-MINE", "CONFIRMED");
        reservation(target, "RM-EXPIRED", "EXPIRED");
        Long others = reservation(other, "RM-OTHER", "CONFIRMED");
        seat(1, mine, "SOLD");
        seat(2, mine, "SOLD");
        seat(3, others, "SOLD");
        leaveRecords(target);
        leaveRecords(other);

        // member_id 를 가진 표를 새로 만들면 여기서 걸린다. leaveRecords 와 MemberRemover 에 추가할 것.
        List<String> tables = jdbc.queryForList(
                "select table_name from information_schema.columns where lower(column_name) = 'member_id' "
                        + "and lower(table_schema) = 'public'", String.class);
        assertThat(tables).hasSizeGreaterThanOrEqualTo(8);
        for (String table : tables) {
            assertThat(countOf(table, target)).as(table + " 준비").isPositive();
        }

        memberRemover.remove(target);
        entityManager.flush();

        for (String table : tables) {
            assertThat(countOf(table, target)).as(table).isZero();
            assertThat(countOf(table, other)).as(table + " 다른 회원").isPositive();
        }
        assertThat(jdbc.queryForObject("select count(*) from member where id = ?", Long.class, target)).isZero();
        assertThat(jdbc.queryForList("select status from seat where schedule_id = ? order by seat_no", String.class, scheduleId))
                .containsExactly("AVAILABLE", "AVAILABLE", "SOLD");
        assertThat(remainingSeats()).isEqualTo(9);
    }

    @Test
    void 결제_중인_예매가_있으면_지우지_않는다() {
        seat(1, reservation(target, "RM-PENDING", "PENDING"), "HELD");

        assertThatThrownBy(() -> memberRemover.remove(target))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("결제 중");

        assertThat(countOf("reservation", target)).isEqualTo(1);
        assertThat(remainingSeats()).isEqualTo(7);
    }

    @Test
    void 관리자와_없는_회원은_지울_수_없다() {
        Long admin = member("remove-admin", "ADMIN");

        assertThatThrownBy(() -> memberRemover.remove(admin)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> memberRemover.remove(-1L)).isInstanceOf(NotFoundException.class);
    }

    private long countOf(String table, Long memberId) {
        return jdbc.queryForObject("select count(*) from " + table + " where member_id = ?", Long.class, memberId);
    }

    private int remainingSeats() {
        return jdbc.queryForObject(
                "select remaining_seats from performance_schedule where id = ?", Integer.class, scheduleId);
    }

    private Long member(String loginId, String role) {
        jdbc.update("insert into member(login_id, password, nickname, auth_provider, role, created_at) "
                + "values (?, 'x', '테스트', 'LOCAL', ?, '2031-03-01 10:00:00')", loginId, role);
        return jdbc.queryForObject("select id from member where login_id = ?", Long.class, loginId);
    }

    private Long reservation(Long memberId, String no, String status) {
        jdbc.update("insert into reservation(reservation_no, member_id, schedule_id, status, amount, created_at, "
                + "hold_expires_at) values (?, ?, ?, ?, 10000, '2031-03-01 12:00:00', '2031-03-01 12:05:00')",
                no, memberId, scheduleId, status);
        return jdbc.queryForObject("select id from reservation where reservation_no = ?", Long.class, no);
    }

    private void seat(int seatNo, Long reservationId, String status) {
        jdbc.update("insert into seat(schedule_id, section, row_no, seat_no, grade, price, status, aisle_after, "
                + "reservation_id, version) values (?, '1층', 1, ?, 'A', 10000, ?, false, ?, 0)",
                scheduleId, seatNo, status, reservationId);
    }

    private void leaveRecords(Long memberId) {
        String at = "2031-03-01 12:00:00";
        // 선점 표의 기본키는 좌석 번호다. 실제 좌석과 겹치지 않게 음수를 쓴다.
        jdbc.update("insert into seat_hold(seat_id, member_id, expires_at) values (?, ?, ?)", -memberId, memberId, at);
        jdbc.update("insert into wishlist(member_id, performance_id, created_at) values (?, ?, ?)", memberId, performanceId, at);
        jdbc.update("insert into notification(member_id, performance_id, type, created_at) "
                + "values (?, ?, 'SCHEDULE_OPENED', ?)", memberId, performanceId, at);
        jdbc.update("insert into restock_subscription(member_id, schedule_id, created_at) values (?, ?, ?)", memberId, scheduleId, at);
        jdbc.update("insert into saved_search(member_id, label, created_at) values (?, '검색', ?)", memberId, at);
        jdbc.update("insert into review(member_id, performance_id, nickname, rating, content, created_at) "
                + "values (?, ?, '테스트', 5, '좋아요', ?)", memberId, performanceId, at);
        jdbc.update("insert into password_reset_token(member_id, token, expires_at, created_at) values (?, ?, ?, ?)",
                memberId, "token-" + memberId, at, at);
    }
}
