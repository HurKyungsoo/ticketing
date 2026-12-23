package com.portfolio.ticket.repository;

import org.springframework.data.jpa.repository.Modifying;
import com.portfolio.ticket.domain.Seat;
import com.portfolio.ticket.domain.SeatStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    List<Seat> findByScheduleIdOrderBySectionAscRowNoAscSeatNoAsc(Long scheduleId);

    long countByScheduleIdAndStatus(Long scheduleId, SeatStatus status);

    /**
     * 이 회원이 이 회차에 이미 보유한 좌석 수 (결제대기 HELD + 확정 SOLD 합산).
     * 1인당 매수 제한 체크용. AVAILABLE(취소/만료로 풀린 좌석)은 reservation 이 끊겨 있어 제외된다.
     */
    long countByScheduleIdAndReservationMemberIdAndStatusIn(
            Long scheduleId, Long memberId, List<SeatStatus> statuses);

    /**
     * 비관적 쓰기 락 (SELECT ... FOR UPDATE).
     * 타임아웃을 주지 않으면 오픈런 때 커넥션이 통째로 묶인다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query("select s from Seat s where s.id = :id")
    Optional<Seat> findByIdForUpdate(@Param("id") Long id);

    /** 낙관적 락 비교용 - 락 힌트 없이 그냥 조회 */
    @Query("select s from Seat s where s.id = :id")
    Optional<Seat> findByIdPlain(@Param("id") Long id);

    /**
     * 회차의 좌석 전부를 잠근다. 회차를 지우기 전에, 그 사이 누가 좌석을 잡지 못하게 한다.
     * 락 순서 규칙(Seat → PerformanceSchedule)을 지키려고 회차보다 먼저 부른다. 타임아웃 3초.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query("select s from Seat s where s.schedule.id = :scheduleId")
    List<Seat> findAllByScheduleIdForUpdate(@Param("scheduleId") Long scheduleId);

    /**
     * 회차의 빈 좌석 중 어떤 예매와도 이어지지 않은 것을 지운다. 지난 회차 정리용.
     * 판매·선점된 좌석과, 예매에 연결된 좌석(예매 내역이 가리킨다)은 남는다.
     */
    @Modifying
    @Query("delete from Seat t where t.schedule.id = :scheduleId and t.status = :status and t.reservation is null")
    int deleteUnusedBySchedule(@Param("scheduleId") Long scheduleId, @Param("status") SeatStatus status);

    /**
     * 회차의 좌석을 쿼리 한 번으로 지운다. 반드시 {@link #findAllByScheduleIdForUpdate} 로 잠그고
     * 모두 비어 있는지 확인한 뒤에 부른다.
     *
     * <p>{@code deleteAllInBatch(좌석 목록)} 은 좌석 수만큼 {@code id = ? or id = ? ...} 를 이어 붙인
     * 쿼리를 만드는데, 1,500석 회차에서 쿼리 해석이 운영 스레드 스택(512KB)을 넘겨
     * {@code StackOverflowError} 가 났다. 좌석 수와 상관없이 조건이 하나인 이 쿼리를 쓴다.
     */
    @Modifying
    @Query("delete from Seat s where s.schedule.id = :scheduleId")
    int deleteAllByScheduleId(@Param("scheduleId") Long scheduleId);

    /** 이 회원의 예매에 묶인 좌석. 잠글 순서(오름차순)대로 준다. */
    @Query("select s.id from Seat s where s.reservation.memberId = :memberId order by s.id")
    List<Long> findIdsByReservationMemberId(@Param("memberId") Long memberId);
}
