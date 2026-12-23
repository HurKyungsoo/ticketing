package com.portfolio.ticket.service;

import com.portfolio.ticket.domain.Member;
import com.portfolio.ticket.domain.MemberRole;
import com.portfolio.ticket.domain.PerformanceSchedule;
import com.portfolio.ticket.domain.Seat;
import com.portfolio.ticket.domain.SeatStatus;
import com.portfolio.ticket.external.ExternalInventoryClient;
import com.portfolio.ticket.repository.MemberRepository;
import com.portfolio.ticket.repository.NotificationRepository;
import com.portfolio.ticket.repository.PasswordResetTokenRepository;
import com.portfolio.ticket.repository.PerformanceScheduleRepository;
import com.portfolio.ticket.repository.ReservationRepository;
import com.portfolio.ticket.repository.RestockSubscriptionRepository;
import com.portfolio.ticket.repository.ReviewRepository;
import com.portfolio.ticket.repository.SavedSearchRepository;
import com.portfolio.ticket.repository.SeatHoldRepository;
import com.portfolio.ticket.repository.SeatRepository;
import com.portfolio.ticket.repository.WishlistRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 회원과 그 회원이 남긴 기록을 모두 지운다. 이용자의 삭제 요청을 처리하는 용도다.
 *
 * <p>{@code member_id} 에는 FK 가 없어 DB 가 빠뜨린 표를 알려주지 않는다. member_id 를 가진 표를
 * 새로 만들면 여기에도 추가해야 한다 — {@code MemberRemoverTest} 가 빠진 표를 찾아 실패한다.
 *
 * <p>확정된 예매의 토스 환불은 부르지 않는다. 이 사이트의 결제는 전부 테스트 결제라 돌려줄 돈이 없다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MemberRemover {

    private final MemberRepository memberRepository;
    private final SeatRepository seatRepository;
    private final PerformanceScheduleRepository scheduleRepository;
    private final ReservationRepository reservationRepository;
    private final SeatHoldRepository seatHoldRepository;
    private final WishlistRepository wishlistRepository;
    private final NotificationRepository notificationRepository;
    private final RestockSubscriptionRepository restockSubscriptionRepository;
    private final SavedSearchRepository savedSearchRepository;
    private final ReviewRepository reviewRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final ExternalInventoryClient externalInventoryClient;
    private final ApplicationEventPublisher events;

    /**
     * @throws IllegalStateException 관리자 계정이거나, 결제 중인 예매가 있어 지금은 지울 수 없을 때
     */
    @Transactional
    public void remove(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new NotFoundException("회원을 찾을 수 없습니다."));
        if (member.getRole() == MemberRole.ADMIN) {
            throw new IllegalStateException("관리자 계정은 삭제할 수 없습니다.");
        }

        releaseSeats(memberId);

        // 락을 잡은 뒤에 이 회원이 새 예매를 만들었다면, 그 좌석이 예매를 가리키고 있어 아래 삭제가
        // FK 위반으로 실패하고 전체가 되돌아간다. 반쯤 지워진 상태로는 남지 않는다.
        seatHoldRepository.deleteAllByMemberId(memberId);
        int reservations = reservationRepository.deleteAllByMemberId(memberId);
        wishlistRepository.deleteAllByMemberId(memberId);
        notificationRepository.deleteAllByMemberId(memberId);
        restockSubscriptionRepository.deleteAllByMemberId(memberId);
        savedSearchRepository.deleteAllByMemberId(memberId);
        reviewRepository.deleteAllByMemberId(memberId);
        passwordResetTokenRepository.deleteAllByMemberId(memberId);
        memberRepository.deleteById(memberId);

        log.info("회원 삭제. memberId={}, 예매 {}건", memberId, reservations);
    }

    /** 락 순서: Seat(오름차순) -> PerformanceSchedule(오름차순). CLAUDE.md 동시성 규칙. */
    private void releaseSeats(Long memberId) {
        List<Seat> seats = new ArrayList<>();
        for (Long seatId : seatRepository.findIdsByReservationMemberId(memberId)) {
            Seat seat = seatRepository.findByIdForUpdate(seatId).orElse(null);
            // ID 를 읽고 잠그는 사이에 취소·만료되어 풀렸거나 남에게 다시 팔린 좌석은 건드리지 않는다.
            if (seat == null || seat.getReservation() == null
                    || !memberId.equals(seat.getReservation().getMemberId())) {
                continue;
            }
            if (seat.getStatus() == SeatStatus.HELD) {
                throw new IllegalStateException("결제 중인 예매가 있습니다. 결제가 끝나거나 만료된 뒤 다시 시도해 주세요.");
            }
            seats.add(seat);
        }

        Map<Long, Integer> releasedBySchedule = new TreeMap<>();
        for (Seat seat : seats) {
            releasedBySchedule.merge(seat.getSchedule().getId(), 1, Integer::sum);
            seat.release();
        }
        releasedBySchedule.forEach((scheduleId, count) -> {
            PerformanceSchedule schedule = scheduleRepository.findByIdForUpdate(scheduleId)
                    .orElseThrow(() -> new IllegalStateException("회차 없음"));
            for (int i = 0; i < count; i++) {
                schedule.increaseRemaining();
            }
            externalInventoryClient.notifyReleased(scheduleId, count);
            events.publishEvent(new SeatsReleasedEvent(scheduleId));
        });
    }
}
