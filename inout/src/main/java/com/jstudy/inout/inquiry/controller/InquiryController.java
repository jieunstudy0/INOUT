package com.jstudy.inout.inquiry.controller;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import com.jstudy.inout.ai.service.AiCsService;
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.inquiry.dto.InquiryCreateRequest;
import com.jstudy.inout.inquiry.dto.InquiryDetailResponse;
import com.jstudy.inout.inquiry.dto.InquiryListResponse;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import com.jstudy.inout.inquiry.service.InquiryService;
import com.jstudy.inout.inquiry.service.InquiryService.InquiryFileResource;

import lombok.RequiredArgsConstructor;

@Tag(name = "1:1 문의 관리", description = "가맹점 직원·점주의 문의 등록 및 역할별 조회 API")
@RestController
@RequiredArgsConstructor
public class InquiryController {

    private final InquiryService inquiryService;
    private final AiCsService aiCsService;

    // ─── 공통: 문의 작성 (직원 / 점주 모두 가능) ──────────────────────────────────
    @Operation(summary = "문의글 작성 (파일 첨부 포함)",
               description = "직원 또는 점주가 본사(ADMIN) 또는 점주(OWNER)를 대상으로 문의글을 작성합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "문의 등록 성공"),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 데이터")
    })
    @PostMapping(path = "/api/inquiry", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'OWNER')")
    public ResponseEntity<?> createInquiry(
            @Valid @ModelAttribute InquiryCreateRequest request,
            @AuthenticationPrincipal CustomUserDetails principal) {
        Long inquiryId = inquiryService.createInquiry(principal.getUser().getId(), request);
        return ResponseResult.success("문의가 등록되었습니다.", inquiryId);
    }

    // ─── 공통: 문의 상세 조회 ────────────────────────────────────────────────────
    @Operation(summary = "문의글 상세 조회",
               description = "특정 문의글의 상세 내용 + 댓글을 조회합니다. 작성자 본인, 같은 매장 점주, 또는 관리자만 가능합니다.")
    @GetMapping("/api/inquiry/{inquiryId}")
    public ResponseEntity<?> getInquiryDetail(
            @Parameter(description = "조회할 문의글 ID") @PathVariable("inquiryId") Long inquiryId,
            @AuthenticationPrincipal CustomUserDetails principal) {
        boolean isAdmin = hasRole(principal, "ROLE_ADMIN");
        InquiryDetailResponse detail = inquiryService.getInquiryDetail(
                inquiryId, principal.getUser().getId(), isAdmin, ownerStoreId(principal));
        return ResponseResult.success("상세 조회 성공", detail);
    }

    // ─── 공통: 문의 삭제 ─────────────────────────────────────────────────────────
    @Operation(summary = "문의글 삭제")
    @DeleteMapping("/api/inquiry/{inquiryId}")
    public ResponseEntity<?> deleteInquiry(
            @PathVariable("inquiryId") Long inquiryId,
            @AuthenticationPrincipal CustomUserDetails principal) {
        inquiryService.deleteInquiry(inquiryId, principal.getUser().getId());
        return ResponseResult.successWithMessage("문의글이 삭제되었습니다.");
    }

    // ─── 공통: 첨부파일 다운로드 ──────────────────────────────────────────────────
    @Operation(summary = "문의 첨부파일 받기", description = "문의 글을 볼 수 있는 사람(작성자, 같은 매장 점주, 관리자)만 가능합니다.")
    @GetMapping("/api/inquiry/{inquiryId}/download")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'OWNER', 'ADMIN')")
    public ResponseEntity<Resource> downloadInquiryFile(
            @PathVariable("inquiryId") Long inquiryId,
            @AuthenticationPrincipal CustomUserDetails principal) {
        boolean isAdmin = hasRole(principal, "ROLE_ADMIN");
        InquiryFileResource file = inquiryService.getInquiryFileResource(
                inquiryId, principal.getUser().getId(), isAdmin, ownerStoreId(principal));
        String encodedName = URLEncoder.encode(file.originalFileName(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + file.originalFileName().replace("\"", "")
                        + "\"; filename*=UTF-8''" + encodedName)
                .body(file.resource());
    }

    // 아래 목록은 모두 keyword(문의 번호·제목·작성자·매장 이름)로 찾을 수 있다
    // ── EMP 탭별 목록 ─────────────────────────────────────────────────────────────
    @Operation(summary = "[직원] 본사 문의 목록", description = "직원이 본사(ADMIN)로 작성한 문의 목록")
    @GetMapping("/api/emp/inquiries/to-admin")
    @PreAuthorize("hasRole('EMPLOYEE')")
    public ResponseEntity<?> empInquiriesToAdmin(
            @RequestParam(name = "keyword", required = false) String keyword, Pageable pageable,
            @AuthenticationPrincipal CustomUserDetails principal) {
        Page<InquiryListResponse> list = inquiryService.getEmpInquiriesByTarget(
                principal.getUser().getId(), InquiryTargetType.ADMIN, keyword, pageable);
        return ResponseResult.success("목록 조회 성공", list);
    }

    @Operation(summary = "[직원] 점주 문의 목록", description = "직원이 점주(OWNER)로 작성한 문의 목록")
    @GetMapping("/api/emp/inquiries/to-owner")
    @PreAuthorize("hasRole('EMPLOYEE')")
    public ResponseEntity<?> empInquiriesToOwner(
            @RequestParam(name = "keyword", required = false) String keyword, Pageable pageable,
            @AuthenticationPrincipal CustomUserDetails principal) {
        Page<InquiryListResponse> list = inquiryService.getEmpInquiriesByTarget(
                principal.getUser().getId(), InquiryTargetType.OWNER, keyword, pageable);
        return ResponseResult.success("목록 조회 성공", list);
    }

    // ── OWNER 탭별 목록 ───────────────────────────────────────────────────────────
    @Operation(summary = "[점주] 매장 직원 문의 목록", description = "매장 직원이 점주에게 보낸 내부 문의 (targetType=OWNER)")
    @GetMapping("/api/owner/inquiries/from-staff")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<?> ownerInquiriesFromStaff(
            @RequestParam(name = "keyword", required = false) String keyword, Pageable pageable,
            @AuthenticationPrincipal CustomUserDetails principal) {
        Long storeId = requireStoreId(principal);
        Page<InquiryListResponse> list = inquiryService.getOwnerInquiriesFromStaff(storeId, keyword, pageable);
        return ResponseResult.success("목록 조회 성공", list);
    }

    @Operation(summary = "[점주] 본사 문의 내역", description = "매장(점주+직원)이 본사로 보낸 문의 (targetType=ADMIN)")
    @GetMapping("/api/owner/inquiries/to-admin")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<?> ownerInquiriesToAdmin(
            @RequestParam(name = "keyword", required = false) String keyword, Pageable pageable,
            @AuthenticationPrincipal CustomUserDetails principal) {
        Long storeId = requireStoreId(principal);
        Page<InquiryListResponse> list = inquiryService.getOwnerInquiriesToAdmin(storeId, keyword, pageable);
        return ResponseResult.success("목록 조회 성공", list);
    }

    @Operation(summary = "[점주] 매장 직원 문의의 AI 답변 초안 만들기",
               description = "우리 매장 직원이 점주에게 보낸 문의만 된다. 초안은 문의에 저장되고 댓글로 달리지는 않는다. 이미 초안이 있으면 409")
    @PostMapping("/api/owner/inquiries/{inquiryId}/ai-draft")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<?> ownerAiDraft(
            @PathVariable("inquiryId") Long inquiryId, @AuthenticationPrincipal CustomUserDetails principal) {
        aiCsService.processSingleInquiry(inquiryId, principal.getUser().getId(), false, requireStoreId(principal));
        return ResponseResult.successWithMessage("AI 답변 초안을 만들었습니다.");
    }

    // ── ADMIN 탭별 목록 ───────────────────────────────────────────────────────────
    @Operation(summary = "[관리자] 답변 대기 문의 목록", description = "본사로 온 문의 중 아직 답변하지 않은 것. 오래 기다린 순")
    @GetMapping("/api/admin/inquiries/waiting")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> adminWaitingInquiries(@RequestParam(name = "keyword", required = false) String keyword, Pageable pageable) {
        return ResponseResult.success("목록 조회 성공", inquiryService.getWaitingInquiries(keyword, pageable));
    }

    @Operation(summary = "[관리자] 가맹점주 문의 목록", description = "점주(ROLE_OWNER)가 본사로 보낸 문의")
    @GetMapping("/api/admin/inquiries/from-owners")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> adminInquiriesFromOwners(@RequestParam(name = "keyword", required = false) String keyword, Pageable pageable) {
        Page<InquiryListResponse> list = inquiryService.getAdminInquiriesFromOwners(keyword, pageable);
        return ResponseResult.success("목록 조회 성공", list);
    }

    @Operation(summary = "[관리자] 매장직원 문의 목록", description = "일반 직원(ROLE_EMPLOYEE)이 본사로 보낸 문의")
    @GetMapping("/api/admin/inquiries/from-employees")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> adminInquiriesFromEmployees(@RequestParam(name = "keyword", required = false) String keyword, Pageable pageable) {
        Page<InquiryListResponse> list = inquiryService.getAdminInquiriesFromEmployees(keyword, pageable);
        return ResponseResult.success("목록 조회 성공", list);
    }

    // ── 헬퍼 ─────────────────────────────────────────────────────────────────────
    /** 점주일 때만 그 매장 번호. 직원·본사는 null */
    private Long ownerStoreId(CustomUserDetails principal) {
        return hasRole(principal, "ROLE_OWNER") && principal.getUser().getStore() != null
                ? principal.getUser().getStore().getId() : null;
    }

    private boolean hasRole(CustomUserDetails principal, String roleName) {
        return principal.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(roleName));
    }

    private Long requireStoreId(CustomUserDetails principal) {
        if (principal.getUser().getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED);
        }
        return principal.getUser().getStore().getId();
    }
}