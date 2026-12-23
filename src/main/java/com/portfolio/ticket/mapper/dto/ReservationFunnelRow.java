package com.portfolio.ticket.mapper.dto;

import lombok.Getter;
import lombok.Setter;

/** 기간 안에 시작된 예매가 어디까지 갔는지. attempts 는 나머지 다섯의 합이다. */
@Getter
@Setter
public class ReservationFunnelRow {
    private long attempts;
    private long confirmed;
    private long canceledAfterPayment;
    private long canceledBeforePayment;
    private long expired;
    private long pending;

    /** 결제 화면까지 마친 예매. 나중에 취소했어도 결제는 한 것이라 포함한다. */
    public long getPaid() {
        return confirmed + canceledAfterPayment;
    }

    /** 결제까지 간 비율(%). 아직 결제 중인 예매는 결과를 모르므로 분모에서 뺀다. */
    public double getPaidRate() {
        long finished = attempts - pending;
        return finished == 0 ? 0.0 : getPaid() * 100.0 / finished;
    }
}
