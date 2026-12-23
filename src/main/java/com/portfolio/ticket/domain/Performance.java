package com.portfolio.ticket.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 공연. 공공데이터 API 로 수집되며 externalId 로 중복 수집을 막는다.
 */
@Entity
@Table(
    name = "performance",
    uniqueConstraints = @UniqueConstraint(name = "uk_performance_external", columnNames = "external_id"),
    indexes = @Index(name = "idx_performance_period", columnList = "startDate, endDate")
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class Performance {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 공공데이터 원본 식별자 (API 별 prefix + 원본 키) */
    @Column(name = "external_id", nullable = false, length = 100)
    private String externalId;

    /** 어느 소스(KOPIS/STANDARD/CULTURE/SEED)에서 왔는지. 필터/카테고리 집계에 쓴다. */
    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", length = 20)
    private SourceType sourceType;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 100)
    private String genre;

    /** genre 원본 문자열을 PerformanceCategoryResolver 로 정규화한 값. 카테고리 필터/탭에 쓴다. */
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private PerformanceCategory category;

    @Column(length = 200)
    private String venue;

    /**
     * KOPIS 공연시설 ID (mt10id, 예: "FC001231"). 시설은 "예술의전당" 같은 건물 단위다.
     * KOPIS 상세에서만 채워지고 다른 소스는 null.
     */
    @Column(name = "venue_facility_id", length = 30)
    private String venueFacilityId;

    /**
     * KOPIS 공연장 ID (mt13id, 예: "FC001231-01"). 시설 안의 개별 홀 단위다.
     *
     * venue(공연장명)는 시설 이름이라 다관 시설을 구분하지 못한다. "예술의전당" 하나에
     * 콘서트홀(2,505석)·오페라극장(2,283석)·CJ토월극장(1,004석)이 섞여 있어서,
     * 이름만으로 좌석 배치를 매칭하면 대부분 틀린 구조를 받게 된다.
     * 표기가 바뀌어도 안 깨지는 홀 단위 키가 필요해서 남긴다.
     */
    @Column(name = "venue_hall_id", length = 30)
    private String venueHallId;

    @Column(length = 300)
    private String address;

    /**
     * 시/도 단위 지역 필터용 (예: "서울특별시"). KOPIS 목록의 area 필드에서만 채워진다.
     * 표준데이터/문화정보는 지역 코드가 따로 없어 null — 지역 필터에서 "기타"로 묶인다.
     */
    @Column(length = 50)
    private String region;

    private Double latitude;
    private Double longitude;

    private LocalDate startDate;
    private LocalDate endDate;

    @Column(length = 500)
    private String posterUrl;

    @Column(length = 1000)
    private String description;

    /** KOPIS 상세(prfage). 표준데이터/문화정보에는 없어서 KOPIS 수집분만 채워진다. */
    @Column(length = 50)
    private String ageLimit;

    /** KOPIS 상세(prfruntime). 예: "1시간 30분". */
    @Column(length = 30)
    private String runningTime;

    /**
     * KOPIS 상세(prfcast). 배우 이름을 쉼표로 나열한 원본 그대로.
     * 필드명을 cast 로 두면 SQL 예약어(CAST 함수)와 충돌해 DDL/쿼리가 깨진다 — castMembers 로 회피.
     */
    @Column(length = 500)
    private String castMembers;

    /** API 가 준 객석수. 좌석 자동 생성의 기준값. */
    private Integer totalSeatCount;

    /** API 가 준 관람요금 문자열에서 파싱한 기준가 */
    private Integer basePrice;

    /** KOPIS 상세를 다시 받아 본 날. 원본에 정보가 없는 공연을 매일 다시 고르지 않으려고 남긴다. */
    private LocalDate detailFetchedOn;

    /** KOPIS dtguidance 원문(요일별 공연 시각). 회차를 실제 시각으로 다시 만들 때 쓴다. */
    private String showTimeGuidance;

    /** KOPIS pcseguidance 원문(등급별 가격). 좌석을 실제 가격으로 다시 만들 때 쓴다. */
    private String priceGuidance;

    /** 회차·좌석을 원문으로 다시 만든 날. 한 번 만든 공연을 매일 다시 고르지 않으려고 남긴다. */
    private LocalDate schedulesRebuiltOn;

    private static final int INTRO_IMAGES_MAX_LENGTH = 4000;

    /**
     * KOPIS 상세(styurls)의 소개 이미지 주소. 한 줄에 하나씩 둔다.
     * null 은 아직 확인하지 않은 것, 빈 문자열은 확인했는데 이미지가 없는 것이다 — 상세 보충이 이 둘을 구분한다.
     */
    @Column(name = "intro_image_urls", length = INTRO_IMAGES_MAX_LENGTH)
    private String introImageUrls;

    /** 관람료 원문에 적힌 금액. 하나라도 있으면 유료 공연이다 ("어린이 무료, 일반 10,000원"). */
    private static final Pattern PAID_AMOUNT = Pattern.compile("\\d[\\d,]*\\s*원");

    @Builder.Default
    @OneToMany(mappedBy = "performance", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PerformanceSchedule> schedules = new ArrayList<>();

    /**
     * KOPIS 상세(relates)에서만 채워진다. 다른 소스는 항상 빈 목록 — 표준데이터/문화정보에는
     * 대응 개념이 없다. 순서는 원본이 준 순서를 그대로 유지한다(첫 항목을 우선 예매처로 본다).
     */
    @Builder.Default
    @ElementCollection
    @CollectionTable(name = "booking_link", joinColumns = @JoinColumn(name = "performance_id"))
    @OrderColumn(name = "sort_order")
    private List<BookingLink> bookingLinks = new ArrayList<>();

    /**
     * 배치 재수집 시 변경분만 반영. category 는 매번 다시 계산해서 넣는다 — 예전에
     * sourceType/category 컬럼이 없던 시절 저장된 행(null)도 재동기화되면서 자연히 채워진다.
     */
    public void updateFromExternal(String title, String genre, String venue,
                                   String venueFacilityId, String venueHallId, String address,
                                   Double latitude, Double longitude,
                                   LocalDate startDate, LocalDate endDate,
                                   String posterUrl, String description,
                                   String ageLimit, String runningTime, String castMembers,
                                   Integer totalSeatCount, Integer basePrice,
                                   SourceType sourceType, PerformanceCategory category, String region,
                                   List<BookingLink> bookingLinks) {
        this.title = title;
        this.genre = genre;
        this.venue = venue;
        // 주소가 비어 오는 소스가 있다(KOPIS 일부는 "-"). 다른 소스로 채워 둔 주소를 지우지 않는다.
        if (hasAddress(address)) this.address = address;
        // 홀/시설 ID 는 KOPIS 상세에서만 온다. 다른 소스로 갱신될 때 지워지지 않게 한다.
        if (venueFacilityId != null) this.venueFacilityId = venueFacilityId;
        if (venueHallId != null) this.venueHallId = venueHallId;
        // 좌표는 소스에 따라 없을 수 있다. null 로 덮어써서 이미 채워둔 값을 날리지 않는다.
        if (latitude != null) this.latitude = latitude;
        if (longitude != null) this.longitude = longitude;
        this.startDate = startDate;
        this.endDate = endDate;
        if (posterUrl != null) this.posterUrl = posterUrl;
        if (description != null) this.description = description;
        if (ageLimit != null) this.ageLimit = ageLimit;
        if (runningTime != null) this.runningTime = runningTime;
        if (castMembers != null) this.castMembers = castMembers;
        if (totalSeatCount != null) this.totalSeatCount = totalSeatCount;
        if (basePrice != null) this.basePrice = basePrice;
        this.sourceType = sourceType;
        this.category = category;
        this.region = region;
        // 리스트 참조를 통째로 바꾸지 않고 내용만 교체한다 — 그래야 Hibernate 가 관리하는
        // 같은 컬렉션 인스턴스에 그대로 반영되어 orphan 행이 지워지고 새 행이 들어간다.
        this.bookingLinks.clear();
        if (bookingLinks != null) this.bookingLinks.addAll(bookingLinks);
    }

    /**
     * 같은 공연의 다른 소스 항목에서 비어 있는 위치 정보만 채운다 — 중복을 합칠 때 남기는 쪽(대개
     * KOPIS)이 주소가 "-" 인 경우가 있어, 버리는 쪽(문화정보 등)의 주소·좌표를 옮겨 받는다.
     */
    public void fillMissingLocation(String address, Double latitude, Double longitude) {
        if (!hasAddress(this.address) && hasAddress(address)) this.address = address;
        if (this.latitude == null && latitude != null) this.latitude = latitude;
        if (this.longitude == null && longitude != null) this.longitude = longitude;
    }

    private static boolean hasAddress(String a) {
        return a != null && !a.isBlank() && !"-".equals(a.trim());
    }

    public void addSchedule(PerformanceSchedule schedule) {
        this.schedules.add(schedule);
        schedule.assignPerformance(this);
    }

    private static final String KOPIS_EXTERNAL_ID_PREFIX = "KOPIS-";

    public void markDetailFetched(LocalDate fetchedOn) {
        this.detailFetchedOn = fetchedOn;
    }

    /**
     * 기준가를 원문에서 읽은 좌석 최저가로 맞춘다. 원문의 첫 금액(대개 최고 등급)으로 저장된 기존
     * 공연을 바로잡는 용도다. 값이 없거나 이미 같으면 그대로 둔다.
     *
     * @return 바꿨으면 true
     */
    public boolean alignBasePrice(Integer lowestSeatPrice) {
        if (lowestSeatPrice == null || lowestSeatPrice.equals(basePrice)) return false;
        this.basePrice = lowestSeatPrice;
        return true;
    }

    public void markSchedulesRebuilt(LocalDate rebuiltOn) {
        this.schedulesRebuiltOn = rebuiltOn;
    }

    /** 상세를 못 읽어 값이 없으면(null) 받아 둔 주소를 그대로 둔다. 컬럼을 넘는 주소는 통째로 버린다. */
    public void updateIntroImages(List<String> urls) {
        if (urls == null) return;
        StringBuilder joined = new StringBuilder();
        for (String url : urls) {
            int separator = joined.length() == 0 ? 0 : 1;
            if (joined.length() + separator + url.length() > INTRO_IMAGES_MAX_LENGTH) break;
            if (separator == 1) joined.append('\n');
            joined.append(url);
        }
        this.introImageUrls = joined.toString();
    }

    /** 상세를 받아 봤는데 소개 이미지를 못 얻은 경우. 같은 공연을 매일 다시 고르지 않게 표시만 한다. */
    public void markIntroImagesChecked() {
        if (this.introImageUrls == null) this.introImageUrls = "";
    }

    /** 화면용 주소 목록. 원본이 http 로 주기 때문에 https 로 바꿔야 브라우저가 막지 않는다. */
    public List<String> introImages() {
        if (introImageUrls == null || introImageUrls.isEmpty()) return List.of();
        return introImageUrls.lines()
                .map(url -> url.startsWith("http://") ? "https://" + url.substring("http://".length()) : url)
                .toList();
    }

    private static final int GUIDANCE_MAX_LENGTH = 2000;

    /** 상세에서 받은 원문을 남긴다. 다른 소스로 갱신될 때(값 없음) 이미 받아 둔 원문을 지우지 않는다. */
    public void updateGuidance(String showTimeGuidance, String priceGuidance) {
        if (showTimeGuidance != null) this.showTimeGuidance = truncate(showTimeGuidance);
        if (priceGuidance != null) this.priceGuidance = truncate(priceGuidance);
    }

    private static String truncate(String value) {
        return value.length() <= GUIDANCE_MAX_LENGTH ? value : value.substring(0, GUIDANCE_MAX_LENGTH);
    }

    /**
     * KOPIS 공식 상세 페이지로 연결할 mt20id. KOPIS 에서 수집된 공연만 값이 있고,
     * 표준데이터/문화정보/시드 공연은 KOPIS 에 대응 레코드가 없으므로 null.
     *
     * <p>이 사이트의 회차·좌석·가격은 {@code SeatGenerator} 가 만든 것이라 실제 예매처
     * 정보와 다르다 — 화면은 이 값이 있을 때 그 사실을 함께 알리고 공식 페이지로 안내한다.
     */
    public String kopisId() {
        if (sourceType != SourceType.KOPIS || externalId == null
                || !externalId.startsWith(KOPIS_EXTERNAL_ID_PREFIX)) {
            return null;
        }
        return externalId.substring(KOPIS_EXTERNAL_ID_PREFIX.length());
    }

    /**
     * 관람료가 없는 공연인지.
     *
     * <p>수집할 때 관람료에 '무료'가 있으면 기준가를 0 으로 둔다({@code PublicDataParser.price}).
     * 그런데 "어린이 무료, 일반 10,000원" 도 0 이 되므로, 가격 원문이 있으면 금액이 하나도 없을 때만
     * 무료로 본다.
     *
     * <p>이 사이트는 무료 공연의 예매를 받지 않고 관람 방법만 안내한다. 무료 공연은 대부분 현장 입장이나
     * 주최 측 사전 신청이라, 여기서 좌석을 "예매"해도 실제 입장과 아무 관계가 없다. 종전에는 가격을
     * 못 읽은 공연처럼 기본 가격(40,000~75,000원)으로 좌석을 팔았다.
     */
    public boolean isFreeAdmission() {
        if (basePrice == null || basePrice != 0) return false;
        return priceGuidance == null || !PAID_AMOUNT.matcher(priceGuidance).find();
    }
}
