package com.portfolio.ticket;

import com.portfolio.ticket.domain.Performance;
import com.portfolio.ticket.domain.PerformanceCategory;
import com.portfolio.ticket.domain.SourceType;
import com.portfolio.ticket.repository.PerformanceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IntroImageSectionTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    PerformanceRepository performanceRepository;

    private Performance saved;

    @AfterEach
    void tearDown() {
        performanceRepository.delete(saved);
    }

    @Test
    void 소개_이미지가_있으면_https_로_보여_준다() throws Exception {
        String html = detailPage(List.of("http://www.kopis.or.kr/upload/intro.jpg"));

        assertThat(html).contains("작품 소개", "https://www.kopis.or.kr/upload/intro.jpg");
    }

    @Test
    void 소개_이미지가_없으면_영역이_없다() throws Exception {
        assertThat(detailPage(List.of())).doesNotContain("작품 소개", "introImages");
    }

    private String detailPage(List<String> introImages) throws Exception {
        Performance performance = Performance.builder()
                .externalId("KOPIS-INTRO")
                .sourceType(SourceType.KOPIS)
                .title("소개 이미지 테스트")
                .genre("연극")
                .category(PerformanceCategory.PLAY)
                .venue("테스트홀")
                .startDate(LocalDate.now())
                .endDate(LocalDate.now().plusDays(3))
                .build();
        performance.updateIntroImages(introImages);
        saved = performanceRepository.save(performance);
        return mockMvc.perform(get("/performances/{id}", saved.getId()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }
}
