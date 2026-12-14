import client, { unwrap } from './apiClient';

/*
 * AI 어시스턴트. 실패는 창 안에 보여 주므로 오류 토스트는 띄우지 않는다 (silent).
 * 로그인 만료(401)는 다른 요청과 똑같이 apiClient가 처리한다.
 */

/** 서버가 AI를 최대 45초 기다리므로 기본 15초보다 길게 둔다 */
const CHAT_TIMEOUT_MS = 60_000;

export function getAgentStatus() {
  return unwrap(client.get('/ai/agent/status', { silent: true }));
}

/** page: 지금 보는 화면 { path, params } — "이 주문"이 무엇인지 알려 주는 힌트 */
export function chatWithAgent({ conversationId, message, page }, signal) {
  return unwrap(client.post('/ai/agent/chat', { conversationId, message, page }, { silent: true, timeout: CHAT_TIMEOUT_MS, signal }));
}

export function getAgentConversation(conversationId) {
  return unwrap(client.get(`/ai/agent/conversations/${conversationId}`, { silent: true }));
}

export function deleteAgentConversation(conversationId) {
  return unwrap(client.delete(`/ai/agent/conversations/${conversationId}`, { silent: true }));
}
