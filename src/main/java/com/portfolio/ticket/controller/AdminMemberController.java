package com.portfolio.ticket.controller;

import com.portfolio.ticket.security.LoginSessionTerminator;
import com.portfolio.ticket.service.AdminMemberService;
import com.portfolio.ticket.service.MemberRemover;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 관리자 회원 관리. 접근 제어는 SecurityConfig 의 "/admin/**" 규칙이 맡는다. */
@Controller
@RequestMapping("/admin/members")
@RequiredArgsConstructor
public class AdminMemberController {

    private final AdminMemberService adminMemberService;
    private final MemberRemover memberRemover;
    private final LoginSessionTerminator loginSessionTerminator;

    @GetMapping
    public String list(@RequestParam(required = false) String q,
                       @RequestParam(defaultValue = "1") int page,
                       Model model) {
        model.addAttribute("q", q);
        model.addAttribute("result", adminMemberService.list(q, page));
        return "admin/members";
    }

    @GetMapping("/{memberId}")
    public String detail(@PathVariable Long memberId, Model model) {
        model.addAttribute("member", adminMemberService.detail(memberId));
        return "admin/member-detail";
    }

    @PostMapping("/{memberId}/delete")
    public String delete(@PathVariable Long memberId,
                         @RequestParam(defaultValue = "false") boolean confirmed,
                         RedirectAttributes redirect) {
        String error = null;
        if (!confirmed) {
            error = "삭제하려면 확인란을 체크해 주세요.";
        } else {
            try {
                memberRemover.remove(memberId);
            } catch (IllegalStateException e) {
                error = e.getMessage();
            } catch (DataIntegrityViolationException | PessimisticLockingFailureException e) {
                error = "이 회원이 지금 예매하고 있어 삭제하지 못했습니다. 잠시 뒤 다시 시도해 주세요.";
            }
        }
        if (error != null) {
            redirect.addFlashAttribute("deleteError", error);
            return "redirect:/admin/members/" + memberId;
        }
        loginSessionTerminator.terminate(memberId);
        redirect.addFlashAttribute("deletedMemberId", memberId);
        return "redirect:/admin/members";
    }
}
