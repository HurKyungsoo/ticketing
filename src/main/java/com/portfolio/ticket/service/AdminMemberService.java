package com.portfolio.ticket.service;

import com.portfolio.ticket.domain.AuthProvider;
import com.portfolio.ticket.domain.Member;
import com.portfolio.ticket.domain.MemberRole;
import com.portfolio.ticket.domain.Reservation;
import com.portfolio.ticket.mapper.AdminStatsMapper;
import com.portfolio.ticket.mapper.dto.MemberListRow;
import com.portfolio.ticket.repository.MemberRepository;
import com.portfolio.ticket.repository.NotificationRepository;
import com.portfolio.ticket.repository.ReservationRepository;
import com.portfolio.ticket.repository.ReviewRepository;
import com.portfolio.ticket.repository.SavedSearchRepository;
import com.portfolio.ticket.repository.WishlistRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** 관리자 회원 목록·상세 조회. 이메일은 가려서만 내보낸다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminMemberService {

    private static final int PAGE_SIZE = 30;

    private final AdminStatsMapper adminStatsMapper;
    private final MemberRepository memberRepository;
    private final ReservationRepository reservationRepository;
    private final WishlistRepository wishlistRepository;
    private final ReviewRepository reviewRepository;
    private final SavedSearchRepository savedSearchRepository;
    private final NotificationRepository notificationRepository;

    /** page 는 1부터. */
    public record MemberPage(List<MemberListRow> members, long total, int page, int totalPages) {
    }

    public record MemberDetail(Long id, String loginId, String nickname, String email, AuthProvider authProvider,
                               LocalDateTime createdAt, List<Reservation> reservations,
                               long wishlists, long reviews, long savedSearches, long notifications) {
    }

    public MemberPage list(String keyword, int page) {
        String filter = keyword == null || keyword.isBlank() ? null : keyword.trim();
        long total = adminStatsMapper.countMembers(filter);
        int totalPages = (int) Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        int current = Math.min(Math.max(page, 1), totalPages);

        List<MemberListRow> members = adminStatsMapper.selectMembers(filter, PAGE_SIZE, (current - 1) * PAGE_SIZE);
        members.forEach(member -> {
            member.setEmail(maskEmail(member.getEmail()));
            member.setLoginId(displayLoginId(member.getAuthProvider(), member.getLoginId()));
        });
        return new MemberPage(members, total, current, totalPages);
    }

    public MemberDetail detail(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .filter(found -> found.getRole() != MemberRole.ADMIN)
                .orElseThrow(() -> new NotFoundException("회원을 찾을 수 없습니다."));

        return new MemberDetail(member.getId(), displayLoginId(member.getAuthProvider(), member.getLoginId()),
                member.getNickname(), maskEmail(member.getEmail()), member.getAuthProvider(), member.getCreatedAt(),
                reservationRepository.findAllWithScheduleByMemberId(memberId),
                wishlistRepository.countByMemberId(memberId), reviewRepository.countByMemberId(memberId),
                savedSearchRepository.countByMemberId(memberId), notificationRepository.countByMemberId(memberId));
    }

    /** 소셜 계정의 아이디는 제공자가 준 식별자라 볼 일이 없다. */
    private static String displayLoginId(AuthProvider provider, String loginId) {
        return provider == AuthProvider.LOCAL ? loginId : null;
    }

    /** airforce@naver.com -> air***@naver.com. 앞부분이 세 글자 이하면 첫 글자만 남긴다. */
    static String maskEmail(String email) {
        if (email == null) {
            return null;
        }
        int at = email.indexOf('@');
        if (at < 1) {
            return "***";
        }
        return email.substring(0, at > 3 ? 3 : 1) + "***" + email.substring(at);
    }
}
