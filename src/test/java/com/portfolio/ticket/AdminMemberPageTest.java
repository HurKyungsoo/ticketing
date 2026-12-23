package com.portfolio.ticket;

import com.portfolio.ticket.domain.Member;
import com.portfolio.ticket.domain.MemberRole;
import com.portfolio.ticket.repository.MemberRepository;
import com.portfolio.ticket.security.CustomUserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminMemberPageTest {

    @Autowired MockMvc mockMvc;
    @Autowired MemberRepository memberRepository;
    @Autowired SessionRegistry sessionRegistry;

    private CustomUserDetails admin;
    private CustomUserDetails member;

    @BeforeEach
    void setUp() {
        admin = save("page-admin", MemberRole.ADMIN);
        member = save("page-member", MemberRole.USER);
    }

    @Test
    void 목록에서_아이디로_찾고_이메일은_가려진다() throws Exception {
        mockMvc.perform(get("/admin/members").param("q", "PAGE-").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("page-member")))
                .andExpect(content().string(containsString("pag***@example.com")))
                .andExpect(content().string(not(containsString("page-member@example.com"))))
                .andExpect(content().string(not(containsString("page-admin"))));
    }

    @Test
    void 검색어의_퍼센트는_와일드카드가_아니다() throws Exception {
        mockMvc.perform(get("/admin/members").param("q", "%").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("조건에 맞는 회원이 없습니다.")));
    }

    @Test
    void 상세에도_이메일은_가려지고_관리자_계정은_열리지_않는다() throws Exception {
        mockMvc.perform(get("/admin/members/{id}", member.getMemberId()).with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("page-member@example.com"))));
        mockMvc.perform(get("/admin/members/{id}", admin.getMemberId()).with(user(admin)))
                .andExpect(status().isNotFound());
    }

    @Test
    void 일반_회원은_보거나_지울_수_없다() throws Exception {
        mockMvc.perform(get("/admin/members").with(user(member))).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/members/{id}/delete", member.getMemberId())
                        .param("confirmed", "true").with(user(member)).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(memberRepository.existsByLoginId("page-member")).isTrue();
    }

    @Test
    void 확인란을_체크하지_않으면_지우지_않는다() throws Exception {
        mockMvc.perform(post("/admin/members/{id}/delete", member.getMemberId()).with(user(admin)).with(csrf()))
                .andExpect(redirectedUrl("/admin/members/" + member.getMemberId()))
                .andExpect(flash().attributeExists("deleteError"));
        assertThat(memberRepository.existsByLoginId("page-member")).isTrue();
    }

    @Test
    void 지우면_그_회원의_로그인만_끊는다() throws Exception {
        sessionRegistry.registerNewSession("member-session", member);
        sessionRegistry.registerNewSession("admin-session", admin);
        try {
            mockMvc.perform(post("/admin/members/{id}/delete", member.getMemberId())
                            .param("confirmed", "true").with(user(admin)).with(csrf()))
                    .andExpect(redirectedUrl("/admin/members"))
                    .andExpect(flash().attribute("deletedMemberId", member.getMemberId()));

            assertThat(memberRepository.existsByLoginId("page-member")).isFalse();
            assertThat(sessionRegistry.getSessionInformation("member-session").isExpired()).isTrue();
            assertThat(sessionRegistry.getSessionInformation("admin-session").isExpired()).isFalse();
        } finally {
            sessionRegistry.removeSessionInformation("member-session");
            sessionRegistry.removeSessionInformation("admin-session");
        }
    }

    private CustomUserDetails save(String loginId, MemberRole role) {
        return new CustomUserDetails(memberRepository.save(Member.builder()
                .loginId(loginId)
                .password("{noop}pw")
                .nickname("테스트")
                .email(loginId + "@example.com")
                .role(role)
                .createdAt(LocalDateTime.now())
                .build()));
    }
}
