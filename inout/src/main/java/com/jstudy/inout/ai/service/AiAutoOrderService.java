package com.jstudy.inout.ai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.repository.ItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiAutoOrderService {

    private final ItemRepository itemRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final AiAutoOrderPersistenceService persistenceService;
    private final ObjectMapper objectMapper;

    @Value("${gemini.api-key:}")
    private String apiKey;

    /** application.properties 에서 모델명을 주입. */
    @Value("${gemini.model:gemini-2.5-flash}")
    private String geminiModel;

    private static final String GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final int MAX_ITEMS_PER_ANALYSIS = 300;
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    /** 상품 32종에 근거 문구까지 받으면 4,096으로는 답이 잘렸다 (JSON 끝이 없어 규칙 계산으로 넘어감). 데모 상품이 64종이 되어 다시 두 배로 */
    private static final int MAX_OUTPUT_TOKENS = 16_384;

    /** 503 / 429 발생 시 최대 재시도 횟수(첫 시도 포함). 2 = 최초 1회 + 재시도 1회. */
    private static final int MAX_RETRY_ATTEMPTS = 2;
    /** 재시도 기본 대기 시간(ms). attempt 번호에 비례해 지수 백오프 적용. */
    private static final long RETRY_BASE_BACKOFF_MS = 1_500L;

    private final RestClient geminiRestClient = buildGeminiRestClient();

    private static RestClient buildGeminiRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MS);
        factory.setReadTimeout(READ_TIMEOUT_MS);
        return RestClient.builder().requestFactory(factory).build();
    }

    record AiOrderRecommendation(Long itemId, boolean needsReorder, int recommendQty, String reason) {}

    /** 초안 결과. ruleBased = AI 답을 받지 못해 규칙 계산으로 만들었다 */
    public record DraftResult(int savedCount, boolean ruleBased) {}

    // ──────────────────────────────────────────────────────────────────
    // Public entry point
    // ──────────────────────────────────────────────────────────────────

    public DraftResult createAutoOrderDraft() {
        if (!StringUtils.hasText(apiKey)) {
            log.error("[AI 자동 발주] gemini.api-key 미설정 — application-secret.properties를 확인하세요.");
            throw new InoutException(ErrorCode.AI_NOT_CONFIGURED);
        }

        List<Item> activeItems = itemRepository.findAllActiveWithVendor();
        if (activeItems.isEmpty()) {
            log.info("[AI 자동 발주] 분석 대상 활성 상품 없음. 발주 초안 생성 건너뜀.");
            return new DraftResult(0, false);
        }
        if (activeItems.size() > MAX_ITEMS_PER_ANALYSIS) {
            log.warn("[AI 자동 발주] 활성 상품 수({})가 1회 분석 한도({})를 초과하여 앞쪽 {}개만 분석합니다.",
                    activeItems.size(), MAX_ITEMS_PER_ANALYSIS, MAX_ITEMS_PER_ANALYSIS);
            activeItems = activeItems.subList(0, MAX_ITEMS_PER_ANALYSIS);
        }

        Map<Long, Long> shippedMap = recentShipments();
        Map<Long, Integer> onOrder = onOrderQuantities();
        Map<Long, Integer> plannedQty = planQuantities(activeItems, shippedMap, onOrder);
        log.info("[AI 자동 발주] 활성 상품 {}개, 최근 {}일 매장 출고 상품 {}개, 계산상 발주 필요 {}개.",
                activeItems.size(), ReorderPlanner.DEMAND_WINDOW_DAYS, shippedMap.size(),
                plannedQty.values().stream().filter(q -> q > 0).count());

        // ── AI 호출 — 실패 시 규칙 기반 폴백 ────────────────────────────
        List<AiOrderRecommendation> recommendations;
        boolean ruleBased = false;
        try {
            String userPrompt = buildPrompt(activeItems, shippedMap, plannedQty, onOrder);
            String rawResponse = callGeminiForJsonArray(userPrompt);
            recommendations = checkAgainstPlan(extractAndParseRecommendations(rawResponse), plannedQty);
            log.info("[AI 자동 발주] Gemini 추천 결과 {}건 사용.", recommendations.size());

        } catch (Exception e) {
            log.warn("[AI 자동 발주] Gemini 일시 장애로 규칙 기반 발주 제안으로 대체합니다. cause={}", e.getMessage());
            recommendations = buildRuleBasedRecommendations(activeItems, shippedMap, plannedQty);
            ruleBased = true;
            log.info("[AI 자동 발주] 규칙 기반 대체 추천 {}건 산출 완료.", recommendations.size());
        }

        if (recommendations.isEmpty()) {
            log.info("[AI 자동 발주] 재고 보충이 시급한 상품 없음. 발주 초안 생성 건너뜀.");
            return new DraftResult(0, ruleBased);
        }

        Map<Long, Item> itemMap = activeItems.stream()
                .collect(Collectors.toMap(Item::getItemId, item -> item));
        return new DraftResult(persistenceService.saveDraftOrder(itemMap, recommendations, ruleBased), ruleBased);
    }

    /**
     * 상품별 계산 발주량. 이미 주문해 둔(입고 제안·입고 대기) 수량은 곧 들어올 재고로 보고 덜 산다
     * — "창고 재고 + 주문 중 수량"으로 계산해 같은 품목을 또 제안하지 않게 한다.
     */
    static Map<Long, Integer> planQuantities(List<Item> items, Map<Long, Long> shippedMap, Map<Long, Integer> onOrder) {
        Map<Long, Integer> plannedQty = new HashMap<>();
        for (Item item : items) {
            plannedQty.put(item.getItemId(), ReorderPlanner.recommendQty(
                    stockOf(item) + onOrder.getOrDefault(item.getItemId(), 0), safetyOf(item),
                    shippedMap.getOrDefault(item.getItemId(), 0L), item.leadTimeDays()));
        }
        return plannedQty;
    }

    /** 이미 주문해 두고 아직 들어오지 않은 수량 (상품별) */
    Map<Long, Integer> onOrderQuantities() {
        Map<Long, Integer> result = new HashMap<>();
        for (Object[] row : orderDetailRepository.sumOnOrderHqPurchaseByItem()) {
            int qty = ((Number) row[1]).intValue();
            if (qty > 0) result.put(((Number) row[0]).longValue(), qty);
        }
        return result;
    }

    /** 최근 며칠 동안 본사가 매장으로 내보낸 수량 (상품별). 창고 조정·폐기는 수요가 아니라서 세지 않는다. */
    private Map<Long, Long> recentShipments() {
        LocalDateTime since = LocalDateTime.now().minusDays(ReorderPlanner.DEMAND_WINDOW_DAYS);
        Map<Long, Long> shipped = new HashMap<>();
        for (Object[] row : orderDetailRepository.sumShippedToStoresByItem(since)) {
            shipped.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        return shipped;
    }

    /**
     * AI 답을 계산값과 맞춰 본다. 계산상 필요 없는 상품은 빼고, 지나치게 큰 수량은 계산값으로 바꾼다.
     * (AI가 숫자를 잘못 읽어도 수억 원짜리 초안이 나오지 않게)
     */
    static List<AiOrderRecommendation> checkAgainstPlan(List<AiOrderRecommendation> fromAi,
                                                        Map<Long, Integer> plannedQty) {
        List<AiOrderRecommendation> result = new ArrayList<>();
        for (AiOrderRecommendation rec : fromAi) {
            if (!rec.needsReorder() || rec.itemId() == null) continue;
            int planned = plannedQty.getOrDefault(rec.itemId(), 0);
            int qty = ReorderPlanner.checkAiQty(rec.recommendQty(), planned);
            if (qty <= 0) {
                log.info("[AI 자동 발주] itemId={} AI 제안({}개)은 계산상 필요 없어 뺍니다.", rec.itemId(), rec.recommendQty());
                continue;
            }
            String reason = qty == rec.recommendQty() ? rec.reason()
                    : rec.reason() + String.format(" (AI 제안 %d개가 계산값의 %d배를 넘어 %d개로 조정)",
                            rec.recommendQty(), ReorderPlanner.AI_MAX_MULTIPLIER, qty);
            result.add(new AiOrderRecommendation(rec.itemId(), true, qty, reason));
        }
        return result;
    }

    private static int stockOf(Item item) {
        return item.getCurrentStock() != null ? item.getCurrentStock() : 0;
    }

    private static int safetyOf(Item item) {
        return item.getMinStockLevel() != null ? item.getMinStockLevel() : 0;
    }

    // ──────────────────────────────────────────────────────────────────
    // Gemini 호출 — 재시도(exponential backoff)
    // ──────────────────────────────────────────────────────────────────

    private String callGeminiForJsonArray(String userPrompt) {
        String systemInstruction =
                "당신은 프랜차이즈 본사 창고의 구매 발주 담당자입니다. 협력사 구매와 자체 공장 생산 요청의 초안을 만듭니다.\n" +
                "입력: 상품별 현재 재고, 안전재고, 최근 7일 동안 매장으로 내보낸 양, 공급처 입고일수(자체 공장은 생산 기간), 시스템 계산 발주량.\n" +
                "입고까지 걸리는 날은 상품(공급처)마다 다릅니다. 목표 재고 = 안전재고 + 입고일수 동안 나갈 양. 지금 재고가 목표보다 적은 만큼만 주문합니다.\n" +
                "시스템 계산 발주량이 0인 상품은 넣지 마세요. 수량은 계산 발주량을 기준으로, 출고 흐름을 보고 조금 늘리거나 줄일 수 있습니다.\n" +
                "발주가 필요한 상품만 배열에 넣으세요. reason은 숫자를 담아 60자 이내 한 문장으로 씁니다.\n" +
                "순수 JSON 배열만 반환하세요. 형식: [{\"itemId\": 1, \"needsReorder\": true, \"recommendQty\": 25, " +
                "\"reason\": \"재고 5개, 안전재고 20개, 주간 출고 10개라 25개 발주\"}]";

        Map<String, Object> requestBody = Map.of(
                "system_instruction", Map.of("parts", List.of(Map.of("text", systemInstruction))),
                "contents", List.of(Map.of("parts", List.of(Map.of("text", userPrompt)))),
                "generationConfig", generationConfig()
        );

        String url = GEMINI_BASE_URL + geminiModel + ":generateContent?key=" + apiKey;
        Exception lastException = null;

        for (int attempt = 1; attempt <= MAX_RETRY_ATTEMPTS; attempt++) {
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
                    log.error("[AI 자동 발주] Gemini 응답에 candidates 없음: {}", responseBody);
                    throw new InoutException(ErrorCode.AI_INVALID_RESPONSE);
                }
                return candidates.get(0).path("content").path("parts").get(0).path("text").asText();

            } catch (HttpStatusCodeException e) {
                int status = e.getStatusCode().value();
                lastException = e;

                if ((status == 503 || status == 429) && attempt < MAX_RETRY_ATTEMPTS) {
                    long backoff = RETRY_BASE_BACKOFF_MS * attempt;
                    log.warn("[AI 자동 발주] Gemini API {} 응답 (attempt {}/{}). {}ms 후 재시도합니다.",
                            status, attempt, MAX_RETRY_ATTEMPTS, backoff);
                    sleep(backoff);
                } else {
                    log.error("[AI 자동 발주] Gemini API {} 에러 (최종 실패)", status, e);
                    throw new InoutException(ErrorCode.AI_API_ERROR, "AI 서비스 호출에 실패했습니다. 잠시 후 다시 시도해 주세요.");
                }

            } catch (RestClientException e) {
                log.error("[AI 자동 발주] Gemini API 연결 실패 (attempt {})", attempt, e);
                lastException = e;
                if (attempt < MAX_RETRY_ATTEMPTS) {
                    sleep(RETRY_BASE_BACKOFF_MS * attempt);
                } else {
                    throw new InoutException(ErrorCode.AI_API_ERROR, e);
                }

            } catch (InoutException e) {
                throw e;
            } catch (Exception e) {
                log.error("[AI 자동 발주] Gemini 응답 파싱 실패", e);
                throw new InoutException(ErrorCode.AI_PARSE_ERROR, e);
            }
        }

        // 루프를 모두 소진한 경우 (이론상 도달하지 않지만 컴파일러를 위해)
        log.error("[AI 자동 발주] Gemini API 재시도 횟수 초과", lastException);
        throw new InoutException(ErrorCode.AI_API_ERROR, "AI 서비스 호출에 실패했습니다. 잠시 후 다시 시도해 주세요.");
    }

    /**
     * JSON만 받게 하고, 2.5 flash 계열은 생각(thinking) 토큰을 끈다.
     * 생각 토큰도 출력 한도에서 빠져 답이 잘리고 30초 넘게 걸렸다.
     */
    private Map<String, Object> generationConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("temperature", 0.1);
        config.put("maxOutputTokens", MAX_OUTPUT_TOKENS);
        config.put("responseMimeType", "application/json");
        if (geminiModel != null && geminiModel.contains("flash")) {
            config.put("thinkingConfig", Map.of("thinkingBudget", 0));
        }
        return config;
    }

    // ──────────────────────────────────────────────────────────────────
    // 규칙 기반 폴백 — AI 장애 시 안전재고/주간 판매량 기준 자동 산정
    // ──────────────────────────────────────────────────────────────────

    /** AI 호출이 최종 실패한 경우 계산값 그대로 초안을 만든다 ({@link ReorderPlanner}). */
    private List<AiOrderRecommendation> buildRuleBasedRecommendations(
            List<Item> items, Map<Long, Long> shippedMap, Map<Long, Integer> plannedQty) {

        List<AiOrderRecommendation> result = new ArrayList<>();
        for (Item item : items) {
            int qty = plannedQty.getOrDefault(item.getItemId(), 0);
            if (qty <= 0) continue;
            String reason = ReorderPlanner.ruleReason(stockOf(item), safetyOf(item),
                    shippedMap.getOrDefault(item.getItemId(), 0L), item.leadTimeDays(), qty);
            result.add(new AiOrderRecommendation(item.getItemId(), true, qty, reason));
        }
        return result;
    }

    // ──────────────────────────────────────────────────────────────────
    // 프롬프트 빌드
    // ──────────────────────────────────────────────────────────────────

    private String buildPrompt(List<Item> items, Map<Long, Long> shippedMap, Map<Long, Integer> plannedQty,
                               Map<Long, Integer> onOrder) {
        StringBuilder sb = new StringBuilder();
        sb.append("【본사 창고 재고 — 구매 발주 분석】\n");
        sb.append("최근 ").append(ReorderPlanner.DEMAND_WINDOW_DAYS).append("일 매장 출고 기준 / 입고일수는 공급처(협력사·자체 공장)마다 다름\n");
        sb.append("주문중 = 이미 주문하거나 생산을 요청해 아직 들어오지 않은 수량. 현재재고 + 주문중으로 판단하고, 주문중이 충분하면 추천하지 마세요.\n");
        sb.append("itemId | 품목명 | 현재재고 | 주문중 | 안전재고 | 최근7일 매장출고 | 입고일수 | 계산 발주량\n");
        for (Item item : items) {
            sb.append(String.format("- %d | %s | %d | %d | %d | %d | %d | %d%n",
                    item.getItemId(), item.getName(), stockOf(item), onOrder.getOrDefault(item.getItemId(), 0), safetyOf(item),
                    shippedMap.getOrDefault(item.getItemId(), 0L), item.leadTimeDays(),
                    plannedQty.getOrDefault(item.getItemId(), 0)));
        }
        return sb.toString();
    }

    // ──────────────────────────────────────────────────────────────────
    // JSON 파싱
    // ──────────────────────────────────────────────────────────────────

    private List<AiOrderRecommendation> extractAndParseRecommendations(String rawText) {
        String cleaned = rawText
                .replaceAll("(?s)```json\\s*", "")
                .replaceAll("(?s)```\\s*", "")
                .trim();

        int start = cleaned.indexOf('[');
        int end   = cleaned.lastIndexOf(']');
        if (start == -1 || end == -1 || start > end) {
            log.error("[AI 자동 발주] JSON 배열 추출 실패. 원본: {}", rawText);
            throw new InoutException(ErrorCode.AI_PARSE_ERROR);
        }
        String jsonArray = cleaned.substring(start, end + 1);

        try {
            return objectMapper.readValue(jsonArray, new TypeReference<List<AiOrderRecommendation>>() {});
        } catch (Exception e) {
            log.error("[AI 자동 발주] JSON 역직렬화 실패. jsonArray={}", jsonArray, e);
            throw new InoutException(ErrorCode.AI_DESERIALIZE_ERROR, e);
        }
    }

    // ──────────────────────────────────────────────────────────────────
    // 유틸
    // ──────────────────────────────────────────────────────────────────

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            log.warn("[AI 자동 발주] 재시도 대기 중 인터럽트 발생");
        }
    }
}
