package com.portfolio.ticket.mapper.dto;

import com.portfolio.ticket.domain.AuthProvider;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class MemberListRow {
    private Long id;
    private String loginId;
    private String email;
    private AuthProvider authProvider;
    private LocalDateTime createdAt;
    private long reservationCount;
    private long confirmedCount;
    private LocalDateTime lastReservedAt;
}
