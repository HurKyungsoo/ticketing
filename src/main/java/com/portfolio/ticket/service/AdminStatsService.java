package com.portfolio.ticket.service;

import com.portfolio.ticket.domain.AuthProvider;
import com.portfolio.ticket.domain.SourceType;
import com.portfolio.ticket.domain.SyncState;
import com.portfolio.ticket.mapper.AdminStatsMapper;
import com.portfolio.ticket.mapper.dto.ReservationFunnelRow;
import com.portfolio.ticket.mapper.dto.SignupStatRow;
import com.portfolio.ticket.repository.SyncStateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 관리자 대시보드의 운영 지표 — 예매 흐름, 가입 추이, 공공데이터 수집 상태. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminStatsService {

    /**
     * 이 날수 이상 못 받았으면 확인이 필요하다고 본다. 배치가 새벽 4시라 그 전에는 어제 날짜가
     * 정상이고, 하루 실패는 다음 날 스스로 메워진다.
     */
    private static final long STALE_DAYS = 2;

    /** 조회 기간이 이보다 길면(약 10년) 빈 날짜를 채우지 않는다. 날짜 입력 오조작 방어. */
    private static final long MAX_FILLABLE_RANGE_DAYS = 3650;

    private final AdminStatsMapper adminStatsMapper;
    private final SyncStateRepository syncStateRepository;

    public enum SyncHealth { OK, STALE, UNKNOWN }

    public record SourceStatus(String name, LocalDate lastSyncedOn, long daysAgo, SyncHealth health) {
    }

    /** 차트에 바로 넘기는 배열. counts 의 각 목록은 dates 와 길이·순서가 같다. */
    public record SignupTrend(List<LocalDate> dates, Map<AuthProvider, List<Long>> counts) {

        public long total(AuthProvider provider) {
            return counts.get(provider).stream().mapToLong(Long::longValue).sum();
        }

        public long total() {
            return counts.keySet().stream().mapToLong(this::total).sum();
        }
    }

    public ReservationFunnelRow reservationFunnel(LocalDate from, LocalDate to) {
        return adminStatsMapper.selectReservationFunnel(from, to);
    }

    public SignupTrend signupTrend(LocalDate from, LocalDate to) {
        List<SignupStatRow> rows = adminStatsMapper.selectDailySignups(from, to);

        List<LocalDate> dates = fillable(from, to)
                ? from.datesUntil(to.plusDays(1)).toList()
                : rows.stream().map(SignupStatRow::getSignupDate).distinct().toList();

        Map<AuthProvider, List<Long>> counts = new EnumMap<>(AuthProvider.class);
        for (AuthProvider provider : AuthProvider.values()) {
            Map<LocalDate, Long> byDate = rows.stream()
                    .filter(row -> row.getAuthProvider() == provider)
                    .collect(Collectors.toMap(SignupStatRow::getSignupDate, SignupStatRow::getMemberCount));
            counts.put(provider, dates.stream().map(date -> byDate.getOrDefault(date, 0L)).toList());
        }
        return new SignupTrend(dates, counts);
    }

    private boolean fillable(LocalDate from, LocalDate to) {
        return !from.isAfter(to) && ChronoUnit.DAYS.between(from, to) <= MAX_FILLABLE_RANGE_DAYS;
    }

    public List<SourceStatus> sourceStatuses(LocalDate today) {
        Map<SourceType, SyncState> states = syncStateRepository.findAll().stream()
                .collect(Collectors.toMap(SyncState::getSourceType, Function.identity()));

        List<SourceStatus> statuses = new ArrayList<>();
        statuses.add(status("KOPIS", states.get(SourceType.KOPIS), today));
        statuses.add(status("문화정보", states.get(SourceType.CULTURE), today));
        statuses.add(status("표준데이터", states.get(SourceType.STANDARD), today));
        return statuses;
    }

    private SourceStatus status(String name, SyncState state, LocalDate today) {
        if (state == null) {
            return new SourceStatus(name, null, 0, SyncHealth.UNKNOWN);
        }
        long daysAgo = ChronoUnit.DAYS.between(state.getLastSyncedOn(), today);
        return new SourceStatus(name, state.getLastSyncedOn(), daysAgo,
                daysAgo >= STALE_DAYS ? SyncHealth.STALE : SyncHealth.OK);
    }
}
