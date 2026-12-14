package com.jstudy.inout.ai.agent.client;

/** AI 호출. 테스트는 정해 둔 답을 차례로 주는 구현으로 바꿔 쓴다 (실제 Gemini를 부르지 않는다). */
public interface GeminiAgentClient {

    /** API 키가 있어 부를 수 있는지 */
    boolean isConfigured();

    GeminiReply generate(GeminiRequest request);
}
