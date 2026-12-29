package com.jstudy.inout.inquiry.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.inquiry.entity.Inquiry;
import java.util.ArrayList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 문의 목록·상세의 작성자 배지(점주/직원). 두 응답이 같은 규칙을 쓴다 */
class InquiryWriterRoleTest {

    private static Inquiry writtenBy(String roleName) {
        User author = User.builder().id(1L).userRoles(new ArrayList<>()).build();
        author.getUserRoles().add(UserRole.builder().user(author).role(Role.builder().roleName(roleName).build()).build());
        return Inquiry.builder().title("t").content("c").author(author).build();
    }

    @Test
    @DisplayName("점주 역할이 있으면 OWNER, 아니면 EMPLOYEE")
    void ownerOrEmployee() {
        assertThat(InquiryWriterRole.of(writtenBy("ROLE_OWNER"))).isEqualTo("OWNER");
        assertThat(InquiryWriterRole.of(writtenBy("ROLE_EMPLOYEE"))).isEqualTo("EMPLOYEE");
    }

    @Test
    @DisplayName("작성자가 없으면 UNKNOWN")
    void noAuthor() {
        assertThat(InquiryWriterRole.of(Inquiry.builder().title("t").content("c").build())).isEqualTo("UNKNOWN");
    }

    @Test
    @DisplayName("목록과 상세 응답이 같은 배지를 준다")
    void listAndDetailAgree() {
        Inquiry inquiry = writtenBy("ROLE_OWNER");
        assertThat(InquiryListResponse.from(inquiry, false).getWriterRole()).isEqualTo("OWNER");
        assertThat(InquiryDetailResponse.from(inquiry, false, false).getWriterRole()).isEqualTo("OWNER");
    }
}
