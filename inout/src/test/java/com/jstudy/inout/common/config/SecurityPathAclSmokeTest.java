package com.jstudy.inout.common.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.inquiry.service.InquiryCommentService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityPathAclSmokeTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private MailComponent mailComponent;

    @MockBean
    private DeliveryService deliveryService;

    @MockBean
    private InquiryCommentService inquiryCommentService;

    @Test
    @DisplayName("없는 주소도 다른 실패와 같은 모양으로 404를 답한다 (예전에는 본문이 비어 있었다)")
    @WithMockUser(roles = "ADMIN")
    void unknownPathHasSameShape() throws Exception {
        mockMvc.perform(get("/api/admin/no-such-path"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.header.resultCode").value("ENDPOINT_NOT_FOUND"))
                .andExpect(jsonPath("$.header.status").value(404));
    }

    @Test
    @DisplayName("없는 사진을 이미지로 요청해도 500이 아니라 404다")
    @WithMockUser(roles = "ADMIN")
    void missingImageIsNotFound() throws Exception {
        mockMvc.perform(get("/uploads/no-such-image.png").accept(MediaType.IMAGE_PNG))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("로그인하지 않은 요청은 필터에서 401 AUTH_401과 한글 문구를 같은 모양으로 답한다")
    void anonymousGetsSameShape() throws Exception {
        mockMvc.perform(get("/api/owner/deliveries"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.header.resultCode").value("AUTH_401"))
                .andExpect(jsonPath("$.header.status").value(401))
                .andExpect(jsonPath("$.header.message").value("인증 정보가 유효하지 않습니다. 로그인이 필요합니다."));
    }

    @Test
    @DisplayName("ACL - EMPLOYEE가 OWNER 배송 API 호출 시 403 AUTH_403")
    @WithMockUser(roles = "EMPLOYEE")
    void employeeCannotAccessOwnerDeliveries() throws Exception {
        mockMvc.perform(get("/api/owner/deliveries"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.header.resultCode").value("AUTH_403"));
    }

    @Test
    @DisplayName("ACL - EMPLOYEE가 OWNER 대시보드 API 호출 시 403 AUTH_403")
    @WithMockUser(roles = "EMPLOYEE")
    void employeeCannotAccessOwnerDashboard() throws Exception {
        mockMvc.perform(get("/api/owner/dashboard/summary"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.header.resultCode").value("AUTH_403"));
    }

    @Test
    @DisplayName("ACL - 점주는 전 매장 금액이 담긴 본사 대시보드 API를 부를 수 없다")
    @WithMockUser(roles = "OWNER")
    void ownerCannotAccessAdminDashboard() throws Exception {
        for (String url : new String[] {"/api/admin/dashboard/board", "/api/admin/dashboard/statistics"}) {
            mockMvc.perform(get(url)).andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("ACL - OWNER가 ADMIN 배송 관리 API 호출 시 403 AUTH_403")
    @WithMockUser(roles = "OWNER")
    void ownerCannotAccessAdminDeliveries() throws Exception {
        mockMvc.perform(get("/api/admin/deliveries"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.header.resultCode").value("AUTH_403"));
    }

    @Test
    @DisplayName("ACL - EMPLOYEE가 ADMIN 연차 모니터링 API 호출 시 403 AUTH_403")
    @WithMockUser(roles = "EMPLOYEE")
    void employeeCannotAccessAdminVacation() throws Exception {
        mockMvc.perform(get("/api/admin/vacation"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.header.resultCode").value("AUTH_403"));
    }

    @Test
    @DisplayName("ACL - URL 규칙은 통과하고 @PreAuthorize에서 거부되면 500이 아닌 403 AUTH_403")
    @WithMockUser(roles = "ADMIN")
    void methodSecurityDenialReturns403() throws Exception {
        // /api/emp/** 는 ADMIN 허용, 메서드는 EMPLOYEE 전용
        mockMvc.perform(get("/api/emp/inquiries/to-admin"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.header.resultCode").value("AUTH_403"));
    }

    @Test
    @DisplayName("ACL - ADMIN이 문의글 작성 시 메서드 보안 거부 403 AUTH_403")
    @WithMockUser(roles = "ADMIN")
    void adminCannotCreateInquiry() throws Exception {
        // 바인딩·@Valid 검증이 권한 검사보다 먼저 일어나므로, 400에 걸리지 않게 유효한 값을 넣는다
        mockMvc.perform(multipart("/api/inquiry")
                        .param("title", "제목")
                        .param("content", "내용"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.header.resultCode").value("AUTH_403"));
    }

    @Test
    @DisplayName("ACL - 점주는 문의 답변 API를 부를 수 있다 (어느 문의에 쓸 수 있는지는 서비스가 확인)")
    void ownerCanCallInquiryComment() throws Exception {
        User owner = User.builder().id(1L).email("owner@acl-test.com").password("x").status(UserStatus.ACTIVE).build();
        owner.getUserRoles().add(UserRole.builder().user(owner).role(Role.builder().roleName("ROLE_OWNER").build()).build());
        mockMvc.perform(post("/api/inquiry/1/comments")
                        .with(user(new CustomUserDetails(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"test\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ACL - 미인증 사용자가 OWNER API 호출 시 401")
    void anonymousCannotAccessOwnerApi() throws Exception {
        mockMvc.perform(get("/api/owner/users"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ACL - 직원은 점주·본사 근로계약서 API를, 점주는 본사 API를 부를 수 없다")
    @WithMockUser(roles = "EMPLOYEE")
    void contractApisByRole_employee() throws Exception {
        for (String url : new String[] {"/api/owner/contracts", "/api/owner/contracts/1", "/api/admin/contracts", "/api/admin/contracts/1"}) {
            mockMvc.perform(get(url)).andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("ACL - 점주는 본사·직원 근로계약서 API를 부를 수 없다")
    @WithMockUser(roles = "OWNER")
    void contractApisByRole_owner() throws Exception {
        for (String url : new String[] {"/api/admin/contracts", "/api/admin/contracts/1", "/api/emp/contracts", "/api/emp/contracts/1"}) {
            mockMvc.perform(get(url)).andExpect(status().isForbidden());
        }
    }
}
