package com.portfolio.ticket.external;

import com.portfolio.ticket.domain.SourceType;
import com.portfolio.ticket.domain.SyncState;
import com.portfolio.ticket.repository.SyncStateRepository;
import com.portfolio.ticket.service.PastSeatCleanup;
import com.portfolio.ticket.service.ScheduleRegeneration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntFunction;

/**
 * 매일 새벽 4시 공연 데이터 수집 배치.
 *
 * 개발계정 트래픽 제한(보통 일 1,000건) 때문에 실시간 호출이 아니라
 * 배치로 긁어와 로컬 DB 에 적재하는 구조를 택했다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PerformanceSyncScheduler {

    private final PublicPerformanceClient performanceClient;
    private final CulturePerformanceClient cultureClient;
    private final KopisPerformanceClient kopisClient;
    private final PerformanceSyncService syncService;
    private final PublicDataProperties properties;
    private final SyncStateRepository syncStateRepository;
    private final KopisDetailBackfill kopisDetailBackfill;
    private final ScheduleRegeneration scheduleRegeneration;
    private final PastSeatCleanup pastSeatCleanup;

    /**
     * 증분 수집 시 마지막 성공일보다 하루 더 앞에서부터 다시 받는다.
     * afterdate 가 일 단위라, 배치가 도는 도중 등록된 건이 경계에서 새는 것을 막는 안전마진이다.
     * 겹친 만큼은 이미 있는 건이라 갱신만 되고 새로 만들어지지 않는다.
     */
    private static final int OVERLAP_DAYS = 1;

    /**
     * 수동 트리거와 새벽 4시 cron 의 상호배제. 실데이터 배치는 몇 시간씩 걸릴 수 있어
     * 겹칠 가능성이 실재하고, 겹치면 같은 PERFORMANCE_SCHEDULE 행을 두 트랜잭션이 동시에
     * 써서 Concurrent update → 롤백 실패 → 커넥션 파손까지 갔던 사고가 있었다.
     * 앱이 단일 인스턴스로 운영되므로(Lightsail 1대) JVM 안 플래그만으로 충분하다 —
     * 여러 인스턴스로 늘어나면 그때 분산 락으로 바꿀 것.
     */
    private final AtomicBoolean syncRunning = new AtomicBoolean(false);

    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    public void syncDaily() {
        try {
            runSync();
        } catch (SyncAlreadyRunningException e) {
            log.warn("이미 동기화가 진행 중이라 새벽 4시 배치를 건너뜁니다.");
        }
    }

    /** 소스별 동기화 결과. 한쪽이 실패해도 error 에 사유만 담고 나머지 소스는 계속 진행한다. */
    public record SourceSyncResult(int received, int created, int skipped, boolean success, String error) {

        static SourceSyncResult success(int received, int created) {
            return new SourceSyncResult(received, created, received - created, true, null);
        }

        static SourceSyncResult failure(int received, int created, String error) {
            return new SourceSyncResult(received, created, received - created, false, error);
        }
    }

    public record SyncSummary(SourceSyncResult standard, SourceSyncResult culture, SourceSyncResult kopis,
                              LocalDate kopisAfterDate, int purged, int staleSchedulesToppedUp) {

        public int totalCreated() {
            return standard.created() + culture.created() + kopis.created();
        }

        /** KOPIS 를 증분으로 돌렸는지. 표준데이터/문화정보는 afterdate 에 해당하는 파라미터가 없어 항상 전체다. */
        public boolean kopisIncremental() {
            return kopisAfterDate != null;
        }
    }

    public SyncSummary runSync() {
        return runSync(false);
    }

    /**
     * @param full true 면 마지막 수집 이력을 무시하고 전체를 다시 받는다.
     * @throws SyncAlreadyRunningException 이미 다른 동기화가 진행 중이면 시작하지 않고
     *         바로 던진다 — 락 획득에 실패한 이 호출은 아무 작업도 하지 않았으므로
     *         재시도는 호출자(스케줄러의 다음 tick, 관리자의 재요청) 몫으로 남긴다.
     */
    public SyncSummary runSync(boolean full) {
        if (!syncRunning.compareAndSet(false, true)) {
            throw new SyncAlreadyRunningException();
        }
        try {
            return doSync(full);
        } finally {
            syncRunning.set(false);
        }
    }

    private SyncSummary doSync(boolean full) {
        LocalDate startedOn = LocalDate.now();
        SourceSyncResult standard = syncSource("표준데이터", performanceClient::fetchPage);
        SourceSyncResult culture = syncSource("문화정보", cultureClient::fetchPage);

        // 관리자 대시보드의 수집 상태용. 이 두 클라이언트는 호출이 실패해도 빈 목록을 돌려주고,
        // 증분이 없어 정상이면 매번 전체가 내려온다 — 한 건도 못 받았으면 실패로 보고 남기지 않는다.
        if (standard.success() && standard.received() > 0) {
            markSynced(SourceType.STANDARD, startedOn);
        }
        if (culture.success() && culture.received() > 0) {
            markSynced(SourceType.CULTURE, startedOn);
        }

        LocalDate afterDate = full ? null : resolveKopisAfterDate();
        SourceSyncResult kopis = syncSource(
                afterDate == null ? "KOPIS(전체)" : "KOPIS(증분 " + afterDate + " 이후)",
                page -> kopisClient.fetchPage(page, afterDate));

        // 실패한 회차의 날짜를 기준점으로 남기면 그 구간이 영영 수집되지 않는다. 성공했을 때만 갱신한다.
        if (kopis.success()) {
            markSynced(SourceType.KOPIS, startedOn);
        }

        // 상세를 놓친 채 들어와 있는 공연을 채운다. 수집이 막혔던 날은 상세도 막힐 것이므로 건너뛴다.
        int detailBackfilled = kopis.success() ? kopisDetailBackfill.run() : 0;

        // 수집 루프의 skip 은 "다시 내려온" 항목만 막는다. 규칙이 생기기 전에 들어와 이미
        // DB 에 있는 건은 여기서 걷어낸다 (멱등이라 매번 돌려도 안전하다).
        int purged = syncService.purgeNonPerformances();

        // 다른 소스로 따로 들어온 같은 공연을 하나로 합친다. KOPIS 가 마지막에 돌기 때문에
        // 수집 루프만으로는 먼저 들어온 문화정보·표준데이터 쪽 중복을 못 막는다 (멱등).
        int merged = syncService.mergeCrossSourceDuplicates();

        // 외부 응답과 무관한 안전망. 증분 수집은 원본이 안 바뀐 공연을 다시 내려주지 않으므로
        // 위 세 소스 동기화만으로는 오래 안 건드려진 공연의 회차가 계속 빌 수 있다.
        int staleToppedUp = syncService.topUpStaleSchedules();

        // 원문(실제 공연 시각·가격)이 쌓인 공연의 회차·좌석을 다시 만든다. KOPIS 를 부르지 않고
        // 저장된 원문만 쓰므로 수집이 막힌 날에도 돌린다. 실패해도 수집 결과는 그대로 둔다.
        int schedulesRebuilt = 0;
        try {
            schedulesRebuilt = scheduleRegeneration.run().performances();
        } catch (Exception e) {
            log.error("[회차 재생성] 실패. msg={}", e.getMessage(), e);
        }

        // 지난 회차의 빈 좌석을 정리한다. 정해 둔 시간만 쓰고 남으면 다음 날 이어서 한다.
        try {
            pastSeatCleanup.run();
        } catch (Exception e) {
            log.error("[지난 회차 좌석 정리] 실패. msg={}", e.getMessage(), e);
        }

        log.info("전체 동기화 완료. 표준데이터 신규 {}건, 문화정보 신규 {}건, KOPIS 신규 {}건, KOPIS 상세 보충 {}건, 제외 {}건, 중복 합침 {}건, 회차 보충 {}건, 회차 재생성 {}건",
                standard.created(), culture.created(), kopis.created(), detailBackfilled, purged, merged, staleToppedUp, schedulesRebuilt);
        return new SyncSummary(standard, culture, kopis, afterDate, purged, staleToppedUp);
    }

    /** 이력이 없으면(최초 수집, DB 초기화 직후) null 을 반환해 전체 수집으로 떨어뜨린다. */
    private LocalDate resolveKopisAfterDate() {
        return syncStateRepository.findById(SourceType.KOPIS)
                .map(state -> state.getLastSyncedOn().minusDays(OVERLAP_DAYS))
                .orElse(null);
    }

    private void markSynced(SourceType source, LocalDate syncedOn) {
        SyncState state = syncStateRepository.findById(source).orElse(null);
        if (state == null) {
            syncStateRepository.save(SyncState.builder()
                    .sourceType(source)
                    .lastSyncedOn(syncedOn)
                    .build());
            return;
        }
        state.markSyncedOn(syncedOn);
        syncStateRepository.save(state);
    }

    /**
     * 소스 하나를 완전히 격리해서 실행한다. 여기서 예외가 나도 다른 소스 실행에는
     * 영향을 주지 않아야 한다 (CLAUDE.md 외부 API 규칙).
     */
    private SourceSyncResult syncSource(String sourceName, IntFunction<List<ExternalPerformance>> fetcher) {
        log.info("[{}] 동기화 시작", sourceName);
        int received = 0;
        int created = 0;

        try {
            for (int page = 1; page <= properties.getSyncMaxPages(); page++) {
                List<ExternalPerformance> items = fetcher.apply(page);
                if (items.isEmpty()) break;

                PerformanceSyncService.SyncBatchResult result = syncService.sync(items);
                received += result.received();
                created += result.created();
            }
            log.info("[{}] 동기화 완료. 수신 {}건, 신규 {}건", sourceName, received, created);
            return SourceSyncResult.success(received, created);
        } catch (Exception e) {
            log.error("[{}] 동기화 중 예외 발생. 여기까지 수신 {}건, 신규 {}건 반영됨. msg={}",
                    sourceName, received, created, e.getMessage(), e);
            return SourceSyncResult.failure(received, created, e.getMessage());
        }
    }
}
