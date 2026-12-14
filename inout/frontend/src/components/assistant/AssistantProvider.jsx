import { useCallback, useEffect, useRef, useState } from 'react';
import { useLocation } from 'react-router-dom';
import { chatWithAgent, deleteAgentConversation, getAgentConversation, getAgentStatus } from '../../api/agentApi';
import { parseJwtPayload } from '../../utils/headerSync';
import { AssistantContext } from './assistantContext';
import { pageContext } from './pageContext';

/** 대화 번호만 이 탭에 둔다 (내용은 서버에 30분). 같은 탭에 다른 사람이 로그인해도 섞이지 않게 사용자별로 나눈다 */
const storageKey = () => `inout.assistant.${parseJwtPayload()?.sub}`;

/**
 * 어시스턴트의 대화 상태. 레이아웃에 한 번만 두어 화면을 옮겨도 대화가 이어진다.
 * 서버가 꺼져 있다고 하거나 상태를 알 수 없으면 아무것도 그리지 않는다.
 */
export default function AssistantProvider({ children }) {
  const { pathname } = useLocation();
  const [status, setStatus] = useState(null);
  const [messages, setMessages] = useState([]);
  const [restoring, setRestoring] = useState(false);
  const [waiting, setWaiting] = useState(false);
  /** 실패한 질문과 이유 { question, message } */
  const [failure, setFailure] = useState(null);
  const conversationId = useRef(null);
  const request = useRef(null);

  useEffect(() => {
    let alive = true;
    const key = storageKey();

    const start = async () => {
      const loaded = await getAgentStatus().catch(() => null);
      if (!alive || !loaded?.enabled) return;
      const savedId = sessionStorage.getItem(key);
      setRestoring(!!savedId);
      setStatus(loaded);
      if (!savedId) return;
      try {
        const saved = await getAgentConversation(savedId);
        if (!alive) return;
        conversationId.current = savedId;
        setMessages(saved.messages);
      } catch {
        if (alive) sessionStorage.removeItem(key); // 만료된 대화 — 새 대화로 시작한다
      } finally {
        if (alive) setRestoring(false);
      }
    };
    start();

    return () => {
      alive = false;
      request.current?.abort();
      // 로그아웃하면 로그인 정보를 먼저 지우고 이 화면을 떠난다. 그때만 대화 번호도 지운다
      if (!localStorage.getItem('accessToken')) sessionStorage.removeItem(key);
    };
  }, []);

  /** 답을 돌려준다. 실패하거나 멈췄으면 null */
  const ask = useCallback(async (question) => {
    const controller = new AbortController();
    request.current = controller;
    setWaiting(true);
    setFailure(null);
    try {
      const reply = await chatWithAgent(
        { conversationId: conversationId.current, message: question, page: pageContext(pathname) }, controller.signal);
      if (controller.signal.aborted) return null;
      conversationId.current = reply.conversationId;
      sessionStorage.setItem(storageKey(), reply.conversationId);
      setMessages((prev) => [...prev, { role: 'assistant', text: reply.answer, links: reply.links, drafts: reply.drafts, steps: reply.steps }]);
      return reply;
    } catch (err) {
      if (controller.signal.aborted) return null;
      setFailure({ question, message: err?.message });
      return null;
    } finally {
      if (!controller.signal.aborted) setWaiting(false);
    }
  }, [pathname]);

  const send = useCallback((question) => {
    setMessages((prev) => [...prev, { role: 'user', text: question }]);
    return ask(question);
  }, [ask]);

  /** 질문 말풍선은 이미 있으므로 다시 묻기만 한다 */
  const retry = () => ask(failure.question);

  const startNew = () => {
    request.current?.abort(); // 기다리던 답이 새 대화에 끼어들지 않게
    if (conversationId.current) deleteAgentConversation(conversationId.current).catch(() => {}); // 남아도 30분 뒤 지워진다
    conversationId.current = null;
    sessionStorage.removeItem(storageKey());
    setMessages([]);
    setFailure(null);
    setWaiting(false);
  };

  if (!status) return null;
  return (
    <AssistantContext.Provider value={{ status, messages, busy: waiting || restoring, waiting, failure, send, retry, startNew }}>
      {children}
    </AssistantContext.Provider>
  );
}
