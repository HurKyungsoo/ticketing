package com.portfolio.ticket.repository;

import com.portfolio.ticket.domain.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    Optional<PasswordResetToken> findByToken(String token);

    /** 회원을 지울 때 함께 지운다({@link com.portfolio.ticket.service.MemberRemover}). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from PasswordResetToken x where x.memberId = :memberId")
    int deleteAllByMemberId(@Param("memberId") Long memberId);
}
