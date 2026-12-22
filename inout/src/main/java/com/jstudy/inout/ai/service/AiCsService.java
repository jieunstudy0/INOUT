package com.jstudy.inout.ai.service;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.dashboard.service.DashboardService;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.inquiry.entity.Inquiry;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import com.jstudy.inout.inquiry.repository.InquiryRepository;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiCsService {

    private final InquiryRepository inquiryRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final DeliveryRepository deliveryRepository;
    private final DashboardService dashboardService;
    private final AiCsPersistenceService persistenceService;
    private final ObjectMapper objectMapper;

    @Value("${gemini.api-key:}")
    private String apiKey;

    @Value("${gemini.model:gemini-2.5-flash}")
    private String geminiModel;

    private static final String GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final int BATCH_SIZE = 10;
    private static final int RECENT_ORDER_LIMIT = 3;
    private static final int MAX_OUTPUT_TOKENS = 2000;
    private static final Set<String> VALID_CATEGORIES = Set.of("배송", "교환/환불", "기타");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 60_000;

    /** 제어 문자(줄바꿈 등)가 포함된 AI 응답 JSON을 허용하는 전용 파서 */
    private static final ObjectMapper LENIENT_MAPPER = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS)
            .build();

    /** draftAnswer 값만 Greedy하게 추출하는 패턴 (JSON 파싱 실패 시 Fallback) */
    private static final Pattern DRAFT_ANSWER_PATTERN =
            Pattern.compile("\"draftAnswer\"\\s*:\\s*\"(.*?)\"(?:\\s*[,}])",
                    Pattern.DOTALL);

    private record AiCsAnalysis(String category, String draftAnswer) {}

    /** AI가 모르거나 정하면 안 되는 곳에 남기는 빈칸. 화면(utils/aiDraft.js)이 '[확인 후 입력'을 찾아 등록을 막는다 */
    private static final String BLANK_EXAMPLE = "[확인 후 입력: 무엇]";

    /** 작성자를 부르는 말: "{이름} 점주님" 또는 "{이름} 직원님" */
    private static String nameTitle(User author) {
        boolean isOwner = author.getUserRoles().stream().anyMatch(ur -> "ROLE_OWNER".equals(ur.getRole().getRoleName()));
        return author.getName() + (isOwner ? " 점주님" : " 직원님");
    }

    /** 본사로 온 문의: 본사 담당자가 점주·직원에게 보내는 답변 */
    private static String hqInstruction(String requesterNameTitle) {
        return "당신은 프랜차이즈 본사(HQ)의 가맹점 지원 담당 AI입니다. " +
               "문의를 남긴 사람은 일반 소비자가 아니라 매장에서 근무하는 '점주' 또는 '직원'입니다.\n" +
               "제공된 문의 내용과 최근 주문/배송 내역을 참고하여 다음 두 가지를 수행하세요.\n" +
               "1) 문의 카테고리를 반드시 '배송', '교환/환불', '기타' 중 하나로만 분류하세요.\n" +
               "2) 본사 담당자가 검토 후 답장할 수 있도록, 문의에서 묻는 것에 하나씩 답하는 " +
               "친절하고 정중한 한국어 답변 초안을 핵심만 3~4문장 이내로 간결하게 작성하세요. " +
               "필요하다면 최근 주문/배송 상태를 자연스럽게 반영하세요.\n\n" +
               "[필수 작성 규칙]\n" +
               "1. 시작 인사말은 반드시 '" + requesterNameTitle + "'을(를) 사용하여 시작하세요. " +
                  "(예: \"안녕하세요 " + requesterNameTitle + ", 문의해 주신...\")\n" +
               "2. '고객님'이라는 표현은 절대 사용하지 마세요.\n" +
               "3. 본사 담당자로서 매장 현장을 배려하는 공손하고 명확한 B2B 비즈니스 어조를 유지하세요.\n" +
               "4. 제공된 문의와 주문/배송 내역에 없는 날짜·시간·금액·재고·처리 결과를 지어내지 마세요. " +
                  "'오늘 중 발송 예정', '확인 중입니다', '조치했습니다'처럼 확인되지 않은 약속이나 하지 않은 일을 쓰지 마세요.\n" +
               "5. 교환·환불·보상·비용을 승인하거나 거절하지 마세요. " +
                  "'확인 후 안내드리겠습니다'로 미루지 말고, 본사 담당자가 확인하거나 정해야 하는 답은 " +
                  "그 자리에 '" + BLANK_EXAMPLE + "'처럼 빈칸으로 남기세요. (예: \"도착 예정일은 [확인 후 입력: 도착 예정일]입니다.\")\n\n" +
               outputRule(requesterNameTitle);
    }

    /** 점주에게 온 문의: 점주가 우리 매장 직원에게 보내는 답변. 근무·휴무처럼 점주만 정할 수 있는 일은 지어내지 않게 한다 */
    private static String ownerInstruction(String requesterNameTitle) {
        return "당신은 프랜차이즈 매장을 운영하는 '점주'가 자기 매장 '직원'의 문의에 답하는 것을 돕는 AI입니다. " +
               "점주 본인이 직접 쓰는 말투로 작성하세요. 본사가 답하는 것이 아닙니다.\n" +
               "제공된 문의 내용을 파악하여 다음 두 가지를 수행하세요.\n" +
               "1) 문의 카테고리를 반드시 '배송', '교환/환불', '기타' 중 하나로만 분류하세요.\n" +
               "2) 점주가 검토 후 댓글로 달 수 있도록, 문의에서 묻는 것에 하나씩 답하는 " +
               "따뜻하고 정중한 한국어 답변 초안을 3~4문장 이내로 간결하게 작성하세요.\n\n" +
               "[필수 작성 규칙]\n" +
               "1. 시작 인사말은 반드시 '" + requesterNameTitle + "'을(를) 사용하여 시작하세요.\n" +
               "2. '고객님'이나 '본사입니다'라는 표현은 절대 사용하지 마세요.\n" +
               "3. 문의에 없는 날짜·시간·금액·매장 규칙을 지어내지 말고, 휴무·근무 변경·비용을 승인하거나 거절하지 마세요. " +
                  "점주가 정해야 하는 내용은 '" + BLANK_EXAMPLE + "'처럼 빈칸으로 남기세요.\n" +
               "4. 최근 주문 내역은 문의가 주문·배송에 관한 것일 때만 사용하세요.\n\n" +
               outputRule(requesterNameTitle);
    }

    private static String outputRule(String requesterNameTitle) {
        return "[출력 규칙 — 반드시 준수]\n" +
               "- 오직 표준 JSON 형식만 출력하세요. 마크다운 코드블록(```json) · 서문 · 후문 텍스트를 절대 포함하지 마세요.\n" +
               "- JSON 내부 문자열에 줄바꿈이 필요한 경우 반드시 \\n으로 이스케이프 처리하세요.\n" +
               "- 응답 형식: {\"category\": \"배송\", \"draftAnswer\": \"안녕하세요 " + requesterNameTitle + ", ...\"}";
    }

    private final RestClient geminiRestClient = buildGeminiRestClient();

    private static RestClient buildGeminiRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MS);
        factory.setReadTimeout(READ_TIMEOUT_MS);
        return RestClient.builder().requestFactory(factory).build();
    }

    // ─────────────────────────────────────────────────────────────
    // 단건 처리
    // ─────────────────────────────────────────────────────────────

    /**
     * 문의 하나의 초안을 만든다. 답할 사람만 만들 수 있다 (본사 문의는 본사, 점주 문의는 같은 매장 점주).
     * @param ownerStoreId 점주일 때만 그 매장 번호
     */
    public void processSingleInquiry(Long inquiryId, Long userId, boolean hq, Long ownerStoreId) {
        Inquiry inquiry = inquiryRepository.findToDraft(inquiryId)
                .orElseThrow(() -> new InoutException(ErrorCode.INQUIRY_NOT_FOUND));
        if (!inquiry.isReceivedBy(userId, hq, ownerStoreId)) {
            throw new InoutException(ErrorCode.FORBIDDEN, "이 문의의 답변 초안을 만들 수 없습니다.");
        }
        requireApiKey();

        if (inquiry.getAiDraftAnswer() != null && !inquiry.getAiDraftAnswer().isBlank()) {
            throw new InoutException(ErrorCode.AI_DRAFT_ALREADY_EXISTS);
        }

        log.info("[AI CS 자동화] 단건 처리 시작 — inquiryId={}", inquiryId);

        AiCsAnalysis analysis = analyzeInquiry(inquiry);
        String category = resolveCategory(analysis.category());
        persistenceService.updateInquiryAnalysis(inquiryId, category, analysis.draftAnswer());

        evictDashboardCache();
        log.info("[AI CS 자동화] 단건 처리 완료 — inquiryId={}, category={}", inquiryId, category);
    }

    // ─────────────────────────────────────────────────────────────
    // 일괄 처리 (스케줄러)
    // ─────────────────────────────────────────────────────────────

    public int processWaitingInquiries() {
        requireApiKey();

        List<Long> targets = inquiryRepository.findIdsToDraft(PageRequest.of(0, BATCH_SIZE));

        if (targets.isEmpty()) {
            log.info("[AI CS 자동화] 처리 대상 문의 없음. 건너뜀.");
            return 0;
        }
        log.info("[AI CS 자동화] 처리 대상 문의 {}건 감지. Gemini 분석 시작...", targets.size());

        int processedCount = 0;
        for (Long inquiryId : targets) {
            try {
                Inquiry inquiry = inquiryRepository.findToDraft(inquiryId)
                        .orElseThrow(() -> new InoutException(ErrorCode.INQUIRY_NOT_FOUND));
                AiCsAnalysis analysis = analyzeInquiry(inquiry);
                String category = resolveCategory(analysis.category());
                if (persistenceService.updateInquiryAnalysis(inquiryId, category, analysis.draftAnswer())) {
                    processedCount++;
                }
            } catch (Exception e) {
                log.warn("[AI CS 자동화] inquiryId={} 분석 실패. 건너뜀. 사유: {}", inquiryId, e.getMessage());
            }
        }

        if (processedCount > 0) {
            evictDashboardCache();
        }
        log.info("[AI CS 자동화] 총 {}건 중 {}건 분석 완료", targets.size(), processedCount);
        return processedCount;
    }

    // ─────────────────────────────────────────────────────────────
    // 내부 핵심 로직
    // ─────────────────────────────────────────────────────────────

    private AiCsAnalysis analyzeInquiry(Inquiry inquiry) {
        List<OrderRequest> recentOrders = orderRequestRepository
                .findAllByRequestUser_IdOrderByRequestDateDesc(inquiry.getAuthor().getId())
                .stream()
                .limit(RECENT_ORDER_LIMIT)
                .toList();

        String nameTitle = nameTitle(inquiry.getAuthor());
        String systemInstruction = inquiry.getTargetType() == InquiryTargetType.OWNER ? ownerInstruction(nameTitle) : hqInstruction(nameTitle);

        AiCsAnalysis analysis = extractAndParseAnalysis(callGeminiForJsonObject(buildPrompt(inquiry, recentOrders), systemInstruction));
        if (!StringUtils.hasText(analysis.draftAnswer())) {   // 실패한 것을 초안으로 저장하면 다시 만들 수 없다
            throw new InoutException(ErrorCode.AI_PARSE_ERROR);
        }
        return analysis;
    }

    private String buildPrompt(Inquiry inquiry, List<OrderRequest> recentOrders) {
        StringBuilder sb = new StringBuilder();
        sb.append("## 문의 내용\n");
        sb.append("- 제목: ").append(inquiry.getTitle()).append('\n');
        sb.append("- 작성자: ").append(inquiry.getAuthor().getName()).append('\n');
        sb.append("- 본문: ").append(inquiry.getContent()).append("\n\n");

        sb.append("## 작성자의 최근 주문 내역 (최대 ").append(RECENT_ORDER_LIMIT).append("건)\n");
        if (recentOrders.isEmpty()) {
            sb.append("- 최근 주문 내역 없음\n");
        } else {
            for (OrderRequest order : recentOrders) {
                String deliveryDesc = deliveryRepository.findByOrderRequest_Id(order.getId())
                        .map(Delivery::getStatus)
                        .map(DeliveryStatus::getDescription)
                        .orElse("배송 정보 없음");
                sb.append(String.format("- 주문 #%d (%s): 주문상태=%s, 배송상태=%s, 금액=%,d원%n",
                        order.getId(),
                        order.getRequestDate() != null ? order.getRequestDate().format(DATE_FMT) : "-",
                        order.getStatus() != null ? order.getStatus().getDescription() : "알수없음",
                        deliveryDesc,
                        order.getTotalPrice() != null ? order.getTotalPrice() : 0L));
            }
        }
        return sb.toString();
    }

    private String callGeminiForJsonObject(String userPrompt, String systemInstruction) {
        Map<String, Object> requestBody = Map.of(
                "system_instruction", Map.of("parts", List.of(Map.of("text", systemInstruction))),
                "contents", List.of(Map.of("parts", List.of(Map.of("text", userPrompt)))),
                "generationConfig", generationConfig()
        );

        String url = GEMINI_BASE_URL + geminiModel + ":generateContent?key=" + apiKey;

        try {
            String responseBody = geminiRestClient.post()
                    .uri(url)
                    .header("Content-Type", "application/json")
                    .body(requestBody)
                    .retrieve()
                    .body(String.class);

            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode candidates = root.path("candidates");
            if (candidates.isEmpty()) {
                log.error("[AI CS 자동화] Gemini 응답에 candidates 없음: {}", responseBody);
                throw new InoutException(ErrorCode.AI_INVALID_RESPONSE);
            }
            return candidates.get(0).path("content").path("parts").get(0).path("text").asText();

        } catch (RestClientException e) {
            log.error("[AI CS 자동화] Gemini API 호출 실패", e);
            throw new InoutException(ErrorCode.AI_API_ERROR, e);
        } catch (InoutException e) {
            throw e;
        } catch (Exception e) {
            log.error("[AI CS 자동화] Gemini 응답 수신 실패", e);
            throw new InoutException(ErrorCode.AI_PARSE_ERROR, e);
        }
    }

    /** JSON만 받는다. 2.5 flash 계열은 생각(thinking) 토큰이 출력 한도를 먼저 써서 답이 잘리므로 끈다 (AiAutoOrderService와 같다) */
    private Map<String, Object> generationConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("temperature", 0.3);
        config.put("maxOutputTokens", MAX_OUTPUT_TOKENS);
        config.put("responseMimeType", "application/json");
        if (geminiModel != null && geminiModel.contains("flash")) {
            config.put("thinkingConfig", Map.of("thinkingBudget", 0));
        }
        return config;
    }

    /** AI 원본 텍스트에서 JSON 파싱 → 실패하면 정규식으로 답변만 꺼낸다. 그래도 없으면 draftAnswer가 null이다 */
    private AiCsAnalysis extractAndParseAnalysis(String rawText) {
        // 1단계: 마크다운 펜스 및 앞뒤 공백 제거
        String cleaned = rawText
                .replaceAll("(?s)```json\\s*", "")
                .replaceAll("(?s)```\\s*", "")
                .trim();

        // 2단계: { … } 경계 추출
        int start = cleaned.indexOf('{');
        int end   = cleaned.lastIndexOf('}');

        if (start == -1 || end == -1 || start >= end) {
            // JSON이 잘리거나 없는 경우 — Regex로 draftAnswer만 복구 시도
            log.warn("[AI CS 자동화] JSON 경계 탐지 실패 (토큰 초과 가능성). 원본 길이={}자. Fallback 적용.",
                    rawText.length());
            return new AiCsAnalysis("기타", recoverDraftAnswer(cleaned));
        }

        String jsonObject = cleaned.substring(start, end + 1);

        // 3단계: 제어 문자 허용 ObjectMapper로 파싱
        try {
            return LENIENT_MAPPER.readValue(jsonObject, AiCsAnalysis.class);
        } catch (Exception primary) {
            log.warn("[AI CS 자동화] 1차 파싱 실패 ({}). 제어문자 전처리 후 재시도.", primary.getMessage());
        }

        // 4단계: 제어 문자를 이스케이프 처리한 뒤 재시도
        try {
            String sanitized = escapeControlCharsInJsonStrings(jsonObject);
            return LENIENT_MAPPER.readValue(sanitized, AiCsAnalysis.class);
        } catch (Exception secondary) {
            log.warn("[AI CS 자동화] 2차 파싱도 실패. Regex Fallback 적용. 사유: {}", secondary.getMessage());
        }

        // 5단계: Regex로 값만 추출
        return new AiCsAnalysis("기타", recoverDraftAnswer(cleaned));
    }

    /**
     * JSON 문자열 값 내부의 리터럴 제어 문자(\n, \r, \t)를
     * JSON 이스케이프 표현으로 치환합니다.
     * JSON 구조 토큰(따옴표 밖) 영역의 공백은 그대로 둡니다.
     */
    private String escapeControlCharsInJsonStrings(String json) {
        StringBuilder sb = new StringBuilder(json.length());
        boolean inString = false;
        boolean escape   = false;

        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (escape) {
                sb.append(c);
                escape = false;
                continue;
            }
            if (c == '\\') {
                sb.append(c);
                escape = true;
                continue;
            }
            if (c == '"') {
                inString = !inString;
                sb.append(c);
                continue;
            }
            if (inString) {
                switch (c) {
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default   -> sb.append(c);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * JSON 파싱 없이 Regex로 draftAnswer 값만 추출합니다.
     * JSON이 잘린 경우에도 부분 복구가 가능합니다.
     */
    private String recoverDraftAnswer(String text) {
        Matcher m = DRAFT_ANSWER_PATTERN.matcher(text);
        if (m.find()) {
            String value = m.group(1)
                    .replace("\\n", "\n")
                    .replace("\\r", "")
                    .replace("\\\"", "\"");
            log.info("[AI CS 자동화] Regex Fallback으로 draftAnswer 복구 성공.");
            return value;
        }

        // 마지막 수단: "draftAnswer": 이후 텍스트를 잘라내기
        int idx = text.indexOf("\"draftAnswer\"");
        if (idx != -1) {
            String after = text.substring(idx + "\"draftAnswer\"".length()).stripLeading();
            if (after.startsWith(":")) {
                after = after.substring(1).stripLeading();
            }
            if (after.startsWith("\"")) {
                after = after.substring(1);
                int quoteEnd = after.indexOf('"');
                if (quoteEnd > 0) {
                    return after.substring(0, quoteEnd);
                }
                // 끝 따옴표가 잘린 경우: 전체를 그대로 반환
                return after.strip();
            }
        }

        log.warn("[AI CS 자동화] draftAnswer 복구 불가.");
        return null;
    }

    // ─────────────────────────────────────────────────────────────
    // 유틸
    // ─────────────────────────────────────────────────────────────

    private String resolveCategory(String category) {
        return VALID_CATEGORIES.contains(category) ? category : "기타";
    }

    private void requireApiKey() {
        if (!StringUtils.hasText(apiKey)) {
            log.error("[AI CS 자동화] gemini.api-key 미설정 — application-secret.properties를 확인하세요.");
            throw new InoutException(ErrorCode.AI_NOT_CONFIGURED);
        }
    }

    private void evictDashboardCache() {
        try {
            dashboardService.evictDashboardSummary();
        } catch (RuntimeException ex) {
            log.warn("[AI CS 자동화] 대시보드 캐시 무효화 실패(무시). cause={}", ex.getMessage());
        }
    }
}
