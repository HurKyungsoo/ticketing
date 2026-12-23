package com.portfolio.ticket.security;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Component;

/** 회원의 로그인을 모두 끊는다. 지운 회원이 남은 세션으로 예매하면 주인 없는 예매가 생긴다. */
@Component
@RequiredArgsConstructor
public class LoginSessionTerminator {

    private final SessionRegistry sessionRegistry;

    public void terminate(Long memberId) {
        for (Object principal : sessionRegistry.getAllPrincipals()) {
            if (principal instanceof CustomUserDetails user && memberId.equals(user.getMemberId())) {
                sessionRegistry.getAllSessions(principal, false).forEach(SessionInformation::expireNow);
            }
        }
    }
}
