package com.portfolio.ticket.external;

import com.portfolio.ticket.domain.BookingLink;
import com.portfolio.ticket.domain.SeatGrade;
import com.portfolio.ticket.domain.SourceType;
import lombok.Builder;
import lombok.Getter;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

/**
 * 세 API(전국공연행사정보표준데이터 / 한눈에보는문화정보 / KOPIS)의 응답을
 * 하나로 정규화한 중간 모델. 서비스 계층은 이 타입만 안다.
 */
@Getter
@Builder
public class ExternalPerformance {

    private String externalId;
    private SourceType sourceType;
    private String title;
    private String genre;
    private String venue;
    private String address;

    /** KOPIS 공연시설 ID(mt10id) / 공연장 ID(mt13id). KOPIS 상세에서만 채워진다. */
    private String venueFacilityId;
    private String venueHallId;
    /** 시/도 단위 지역 (KOPIS/문화정보의 area). 표준데이터는 없어서 null. */
    private String region;
    private Double latitude;
    private Double longitude;
    private LocalDate startDate;
    private LocalDate endDate;
    private String posterUrl;
    private String description;
    /** 이하 셋은 KOPIS 상세(prfage/prfruntime/prfcast) 전용 — 다른 소스는 null. */
    private String ageLimit;
    private String runningTime;
    private String castMembers;
    /** KOPIS 상세(styurls) 전용. null 이면 상세를 읽지 못한 것이고, 빈 목록이면 이미지가 없는 것이다. */
    private List<String> introImageUrls;
    private Integer totalSeatCount;
    private Integer basePrice;

    /**
     * KOPIS dtguidance(요일별 실제 공연시간) 파싱 결과. 요일 → 그 요일의 공연 시각 목록.
     * null 이면 원본에 회차 개념이 없다는 뜻이고, 그때는 기존 8일치 고정 19시 규칙을 쓴다.
     */
    private Map<DayOfWeek, List<LocalTime>> showTimesByDay;

    /**
     * KOPIS pcseguidance(등급별 실제 가격) 파싱 결과. null 이면 basePrice 에
     * SeatGrade 별 비율(VIP 1.5/R 1.2/S 1.0/A 0.8)을 곱한 기존 방식을 쓴다.
     */
    private Map<SeatGrade, Integer> pricesByGrade;

    /** KOPIS dtguidance 원문. 회차를 나중에 다시 만들 수 있게 저장한다. */
    private String showTimeGuidance;

    /** KOPIS pcseguidance 원문. 회차를 나중에 다시 만들 수 있게 저장한다. */
    private String priceGuidance;

    /** KOPIS 상세(relates) 전용 — 다른 소스는 항상 빈 목록. domain.Performance.bookingLinks 참고. */
    @Builder.Default
    private List<BookingLink> bookingLinks = List.of();

    public boolean isValid() {
        return externalId != null && !externalId.isBlank()
                && title != null && !title.isBlank()
                && startDate != null && endDate != null;
    }
}
