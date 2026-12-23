package com.portfolio.ticket.repository;

import com.portfolio.ticket.domain.SeatHold;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface SeatHoldRepository extends JpaRepository<SeatHold, Long> {

    List<SeatHold> findByExpiresAtBefore(LocalDateTime now);

    /** 회원을 지울 때 함께 지운다({@link com.portfolio.ticket.service.MemberRemover}). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from SeatHold x where x.memberId = :memberId")
    int deleteAllByMemberId(@Param("memberId") Long memberId);
}
