package com.portfolio.ticket.mapper;

import com.portfolio.ticket.mapper.dto.ReservationFunnelRow;
import com.portfolio.ticket.mapper.dto.SignupStatRow;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/** 관리자 대시보드의 운영 지표 집계. 매출 집계는 {@link SeatMapper} 에 있다. */
public interface AdminStatsMapper {

    /** 예매 흐름. 예매를 시작한 날(created_at) 기준이고, 예매가 없어도 0 으로 채운 한 행을 준다. */
    ReservationFunnelRow selectReservationFunnel(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** 일자·가입 경로별 가입자 수. 관리자 계정은 뺀다. 가입이 없는 날은 행이 없다. */
    List<SignupStatRow> selectDailySignups(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
