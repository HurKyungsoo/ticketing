package com.portfolio.ticket.mapper.dto;

import com.portfolio.ticket.domain.AuthProvider;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
public class SignupStatRow {
    private LocalDate signupDate;
    private AuthProvider authProvider;
    private long memberCount;
}
