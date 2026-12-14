package com.jstudy.inout.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.stock.dto.count.StockCountLineResponse;
import com.jstudy.inout.stock.entity.StockCountSheet.AiReading;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** AI 응답을 그대로 믿지 않고, 받아들일 값만 남기는지 확인한다. */
class AiStockCountReaderTest {

    private final AiStockCountReader reader = new AiStockCountReader(new ObjectMapper());

    @Test
    @DisplayName("목록에 없는 줄 번호, 음수·소수·문자 수량은 버리거나 '읽지 못함'(null)으로 바꾼다")
    void parse_filtersInvalidValues() {
        String json = """
                {"sheetCode": "SC251123-0900", "lines": [
                  {"lineNo": 1, "countedQty": 3, "confident": true},
                  {"lineNo": 2, "countedQty": -1, "confident": true},
                  {"lineNo": 3, "countedQty": 2.5, "confident": true},
                  {"lineNo": 4, "countedQty": "7", "confident": true},
                  {"lineNo": 5, "countedQty": 9, "confident": false},
                  {"lineNo": 99, "countedQty": 1, "confident": true}
                ]}
                """;

        AiStockCountReader.Result result = reader.parse(json, recorded(1, 2, 3, 4, 5));

        assertThat(result.sheetCode()).isEqualTo("SC251123-0900");
        assertThat(result.readings()).doesNotContainKey(99);
        assertThat(result.readings().get(1)).isEqualTo(new AiReading(3, true));
        assertThat(result.readings().get(2)).isEqualTo(new AiReading(null, false));
        assertThat(result.readings().get(3)).isEqualTo(new AiReading(null, false));
        assertThat(result.readings().get(4)).isEqualTo(new AiReading(null, false));
        assertThat(result.readings().get(5)).isEqualTo(new AiReading(9, false));
    }

    @Test
    @DisplayName("코드블록으로 감싼 응답도 읽고, sheetCode가 \"null\" 문자열이면 못 읽은 것으로 본다")
    void parse_codeFenceAndNullCode() {
        String text = "```json\n{\"sheetCode\": \"null\", \"lines\": [{\"lineNo\": 1, \"countedQty\": 0, \"confident\": true}]}\n```";

        AiStockCountReader.Result result = reader.parse(text, recorded(1));

        assertThat(result.sheetCode()).isNull();
        assertThat(result.readings().get(1)).isEqualTo(new AiReading(0, true));
    }

    @Test
    @DisplayName("[오인식 방지] 고쳐 쓴 칸(corrected)은 AI가 확실하다고 해도 '확인 필요'로 낮추고 값은 남긴다")
    void parse_correctedCell_notConfident() {
        String json = """
                {"sheetCode": null, "lines": [{"lineNo": 1, "countedQty": 6, "confident": true, "corrected": true}]}
                """;

        AiStockCountReader.Result result = reader.parse(json, Map.of(1, 0));

        assertThat(result.readings().get(1)).isEqualTo(new AiReading(6, false));
    }

    @Test
    @DisplayName("[오인식 방지] 기록보다 크게 늘어난 값(기록 0 → 46)은 지운 숫자를 이어 붙여 읽은 것일 수 있어 '확인 필요'로 낮춘다")
    void parse_suspiciousIncrease_notConfident() {
        String json = """
                {"sheetCode": null, "lines": [
                  {"lineNo": 1, "countedQty": 46, "confident": true},
                  {"lineNo": 2, "countedQty": 5, "confident": true},
                  {"lineNo": 3, "countedQty": 7, "confident": true}
                ]}
                """;
        Map<Integer, Integer> recorded = Map.of(1, 0, 2, 3, 3, 10);

        AiStockCountReader.Result result = reader.parse(json, recorded);

        assertThat(result.readings().get(1)).as("0 → 46은 의심").isEqualTo(new AiReading(46, false));
        assertThat(result.readings().get(2)).as("3 → 5는 그대로 확실").isEqualTo(new AiReading(5, true));
        assertThat(result.readings().get(3)).as("10 → 7(줄어듦)은 그대로 확실").isEqualTo(new AiReading(7, true));
    }

    @Test
    @DisplayName("크게 늘었는지 판단: 기록보다 max(20, 기록×2) 넘게 늘었을 때만")
    void suspiciousIncrease_threshold() {
        assertThat(AiStockCountReader.suspiciousIncrease(0, 20)).isFalse();
        assertThat(AiStockCountReader.suspiciousIncrease(0, 21)).isTrue();
        assertThat(AiStockCountReader.suspiciousIncrease(50, 150)).isFalse();
        assertThat(AiStockCountReader.suspiciousIncrease(50, 151)).isTrue();
        assertThat(AiStockCountReader.suspiciousIncrease(null, 999)).isFalse();
    }

    @Test
    @DisplayName("JSON이 아니면 AI_PARSE_ERROR")
    void parse_notJson() {
        assertThatThrownBy(() -> reader.parse("죄송합니다, 읽을 수 없습니다.", recorded(1)))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(ErrorCode.AI_PARSE_ERROR);
    }

    @Test
    @DisplayName("프롬프트에는 시스템 수량을 넣지 않는다 (AI가 손글씨 대신 인쇄된 값을 베끼지 않게)")
    void prompt_excludesSystemQty() {
        StockCountLineResponse line = StockCountLineResponse.builder()
                .lineNo(1).itemName("원두 1kg").location("C-01").systemQty(12345).build();

        String prompt = reader.buildPrompt("SC251123-0900", List.of(line));

        assertThat(prompt).contains("1. 원두 1kg (위치 C-01)").doesNotContain("12345");
        // 지운 숫자를 이어 붙여 읽지 말라는 규칙과, 고친 칸을 알려 달라는 요청이 들어 있어야 한다
        assertThat(prompt).contains("46이 아니라 6").contains("\"corrected\"");
    }

    /** 줄 번호마다 기록 수량 0인 검사용 표 */
    private static Map<Integer, Integer> recorded(int... lineNos) {
        Map<Integer, Integer> map = new HashMap<>();
        for (int no : lineNos) {
            map.put(no, 0);
        }
        return map;
    }

    @Test
    @DisplayName("API 키가 없으면 Gemini를 부르지 않고 AI_NOT_CONFIGURED")
    void read_withoutApiKey() {
        ReflectionTestUtils.setField(reader, "apiKey", "");

        assertThatThrownBy(() -> reader.read(new byte[] {1}, "image/jpeg", "SC1", List.of()))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(ErrorCode.AI_NOT_CONFIGURED);
    }
}
