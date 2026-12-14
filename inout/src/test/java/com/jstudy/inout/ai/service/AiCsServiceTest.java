package com.jstudy.inout.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.dashboard.service.DashboardService;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.inquiry.entity.Inquiry;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import com.jstudy.inout.inquiry.repository.InquiryRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** 문의 답변 초안: 누가 만들 수 있는지, 누구의 말투로 만드는지, AI가 실패하면 저장하지 않는지 */
class AiCsServiceTest {

    private static final long STORE = 10L;
    private static final long OWNER = 5L;
    private static final long HQ = 1L;

    private final ObjectMapper mapper = new ObjectMapper();
    private final InquiryRepository inquiryRepository = mock(InquiryRepository.class);
    private final OrderRequestRepository orderRepository = mock(OrderRequestRepository.class);
    private final AiCsPersistenceService persistence = mock(AiCsPersistenceService.class);
    private final AiCsService service = new AiCsService(inquiryRepository, orderRepository, mock(DeliveryRepository.class),
            mock(DashboardService.class), persistence, mapper);
    private MockRestServiceServer gemini;
    private String sent = "";

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        gemini = MockRestServiceServer.bindTo(builder).build();
        ReflectionTestUtils.setField(service, "geminiRestClient", builder.build());
        ReflectionTestUtils.setField(service, "apiKey", "test-key");
        ReflectionTestUtils.setField(service, "geminiModel", "gemini-2.5-flash");
    }

    @Test
    @DisplayName("점주는 우리 매장 직원이 점주에게 보낸 문의만 초안을 만들 수 있고, 본사는 본사로 온 문의만 만들 수 있다. 질문한 사람은 만들 수 없다")
    void onlyReceiver() {
        Inquiry toOwner = inquiry(InquiryTargetType.OWNER);
        assertForbidden(toOwner, OWNER, false, STORE + 1);   // 다른 매장 점주
        assertForbidden(toOwner, HQ, true, null);
        assertForbidden(toOwner, toOwner.getAuthor().getId(), false, null);

        Inquiry toHq = inquiry(InquiryTargetType.ADMIN);
        assertForbidden(toHq, OWNER, false, STORE);
        gemini.verify();   // AI를 부르지 않았다
    }

    @Test
    @DisplayName("점주 문의는 점주의 말투로, 본사 문의는 본사 담당자의 말투로 만들어 저장한다")
    void voiceByReceiver() throws Exception {
        answerWith("{\"category\":\"기타\",\"draftAnswer\":\"안녕하세요 한소희 직원님\"}");
        service.processSingleInquiry(load(inquiry(InquiryTargetType.OWNER)), OWNER, false, STORE);
        assertThat(sent).contains("본사가 답하는 것이 아닙니다", "[확인 후 입력: 무엇]", "한소희 직원님", "앞치마 사이즈").doesNotContain("본사(HQ)의 가맹점 지원 담당");
        assertThat(sent).contains("\"thinkingBudget\":0");
        verify(persistence).updateInquiryAnalysis(7L, "기타", "안녕하세요 한소희 직원님");

        gemini.reset();
        answerWith("{\"category\":\"배송\",\"draftAnswer\":\"본사 답변\"}");
        service.processSingleInquiry(load(inquiry(InquiryTargetType.ADMIN)), HQ, true, null);
        assertThat(sent).contains("본사(HQ)의 가맹점 지원 담당", "지어내지 마세요", "[확인 후 입력: 무엇]").doesNotContain("본사가 답하는 것이 아닙니다");
        verify(persistence).updateInquiryAnalysis(7L, "배송", "본사 답변");
    }

    @Test
    @DisplayName("AI 답에서 초안을 꺼내지 못하면 오류로 알리고 저장하지 않는다 (저장하면 다시 만들 수 없다)")
    void failureIsNotSaved() throws Exception {
        for (String bad : List.of("죄송합니다", "{\"category\":\"기타\",\"draftAnswer\":\"\"}")) {
            gemini.reset();
            answerWith(bad);
            Long id = load(inquiry(InquiryTargetType.OWNER));
            assertThatThrownBy(() -> service.processSingleInquiry(id, OWNER, false, STORE)).extracting("code").isEqualTo(ErrorCode.AI_PARSE_ERROR);
        }
        verify(persistence, never()).updateInquiryAnalysis(any(), any(), any());
    }

    private void assertForbidden(Inquiry inquiry, Long userId, boolean hq, Long ownerStoreId) {
        Long id = load(inquiry);
        assertThatThrownBy(() -> service.processSingleInquiry(id, userId, hq, ownerStoreId)).extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
    }

    private Long load(Inquiry inquiry) {
        when(inquiryRepository.findToDraft(7L)).thenReturn(Optional.of(inquiry));
        return 7L;
    }

    private void answerWith(String text) throws Exception {
        String body = mapper.writeValueAsString(Map.of("candidates", List.of(Map.of("content", Map.of("parts", List.of(Map.of("text", text)))))));
        gemini.expect(anything()).andExpect(r -> sent = ((MockClientHttpRequest) r).getBodyAsString())
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private Inquiry inquiry(InquiryTargetType target) {
        User author = User.builder().id(20L).name("한소희").store(Store.builder().id(STORE).name("연남점").address("서울").build()).build();
        author.getUserRoles().add(UserRole.builder().user(author).role(Role.builder().roleName("ROLE_EMPLOYEE").build()).build());
        return Inquiry.builder().id(7L).title("앞치마 사이즈").content("S로 바꿀 수 있나요?").author(author).targetType(target).build();
    }
}
