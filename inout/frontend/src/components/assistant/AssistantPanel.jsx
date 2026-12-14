import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import AutoGrowTextarea from '../common/AutoGrowTextarea';
import Spinner from '../common/Spinner';
import { Toast } from '../../utils/toast';
import { useAssistant } from './assistantContext';
import AssistantMessage from './AssistantMessage';
import AssistantSuggestions from './AssistantSuggestions';

const MAX_LENGTH = 500;
const isPhone = () => window.matchMedia('(max-width: 767px)').matches;

/**
 * 열어 달라고 해서 바로 옮겨 갈 화면. 이번 답에서 연 것이 하나일 때만이다.
 * 다음 답에도 같은 버튼이 다시 붙을 수 있어, 버튼만 보지 않고 이번에 만든 초안의 버튼인지 본다.
 */
const screenToOpen = (reply) => (reply?.drafts?.length === 1
  ? reply.links.find((l) => l.id === reply.drafts[0].reviewLinkId && l.state?.autoOpen) : undefined);

const HeaderButton = ({ label, path, className = '', ...rest }) => (
  <button type="button" aria-label={label} title={label}
    className={`w-11 h-11 md:w-9 md:h-9 flex items-center justify-center rounded-lg text-slate-600 hover:bg-slate-100 disabled:opacity-40 ${className}`} {...rest}>
    <svg className="w-5 h-5" fill="none" viewBox="0 0 24 24" strokeWidth="1.8" stroke="currentColor" aria-hidden="true">
      <path strokeLinecap="round" strokeLinejoin="round" d={path} />
    </svg>
  </button>
);

/** 채팅 창. 데스크톱은 버튼 위에 뜨는 창, 휴대폰은 전체 화면. 닫아도 대화는 남는다 */
export default function AssistantPanel({ onClose }) {
  const { status, messages, busy, waiting, failure, send, retry, startNew } = useAssistant();
  const [text, setText] = useState('');
  const panel = useRef(null);
  const list = useRef(null);
  const navigate = useNavigate();

  useEffect(() => {
    if (!isPhone()) {
      panel.current.querySelector('textarea')?.focus({ preventScroll: true });
      return undefined;
    }
    // 휴대폰에서 입력칸에 초점을 주면 자판이 올라와 예시 질문을 가린다
    panel.current.focus({ preventScroll: true });
    const before = document.body.style.overflow;
    document.body.style.overflow = 'hidden'; // 뒤 화면이 함께 움직이지 않게
    return () => { document.body.style.overflow = before; };
  }, []);

  // 마지막 질문이 맨 위에 오게 — 답이 길어도 처음부터 읽을 수 있다
  useEffect(() => {
    const questions = list.current.querySelectorAll('[data-question]');
    const last = questions[questions.length - 1];
    if (last) list.current.scrollTop = last.offsetTop - 16;
  }, [messages, waiting, failure]);

  /** 기다리는 동안 창을 닫았으면 보던 화면을 바꾸지 않는다 */
  const openScreen = (reply) => {
    const link = screenToOpen(reply);
    if (!link || !panel.current) return;
    navigate(link.path, { state: { from: 'ai-assistant' } });
    onClose();
    Toast.info('저장한 신청서를 열었습니다. 내용을 확인하고 신청해 주세요.');
  };

  const submit = () => {
    const question = text.trim();
    if (!question || busy) return;
    setText('');
    send(question).then(openScreen);
  };

  const onKeyDown = (e) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) { // 한글을 조합하는 중의 Enter는 글자 확정이다
      e.preventDefault();
      submit();
    }
  };

  const restart = () => {
    startNew();
    setText('');
  };

  return (
    <section ref={panel} role="dialog" aria-label={status.title} tabIndex={-1}
      onKeyDown={(e) => { if (e.key === 'Escape' && !e.nativeEvent.isComposing) onClose(); }}
      className="fixed inset-0 z-[100] md:inset-auto md:right-6 md:bottom-[92px] md:z-[35] lg:z-[45] md:w-[400px] md:h-[min(600px,calc(100dvh-120px))] flex flex-col bg-white md:rounded-2xl md:border md:border-slate-200 md:shadow-[0_8px_32px_rgb(5_23_102/0.18)] outline-none">
      <header className="shrink-0 h-14 pl-1 pr-2 md:pl-4 flex items-center gap-1 border-b border-slate-200">
        <HeaderButton label="뒤로 가기" path="M15.75 19.5L8.25 12l7.5-7.5" className="md:hidden" onClick={onClose} />
        <p className="min-w-0 flex-1 truncate text-[15px] font-semibold text-slate-900">
          {status.title}
          {status.storeName && <span className="font-normal text-slate-500"> · {status.storeName}</span>}
        </p>
        <HeaderButton label="새 대화" path="M12 4.5v15m7.5-7.5h-15" onClick={restart} disabled={messages.length === 0} />
        <HeaderButton label="닫기" path="M6 18L18 6M6 6l12 12" className="hidden md:flex" onClick={onClose} />
      </header>

      <div ref={list} className="relative flex-1 overflow-y-auto overscroll-contain px-4 py-4 space-y-5">
        {messages.length === 0 && !busy && (
          <div>
            <p className="mb-4 text-[15px] text-slate-900 leading-relaxed">
              안녕하세요. 업무를 물어보면 확인해서 알려 드리고, 볼 화면으로 안내해 드려요.
            </p>
            <AssistantSuggestions suggestions={status.suggestions} disabled={busy} onPick={(question) => send(question).then(openScreen)} />
          </div>
        )}
        {messages.map((m, i) => (
          <div key={i} data-question={m.role === 'user' ? '' : undefined}>
            {/* 초안을 확인하러 갈 때는 컴퓨터에서도 닫는다. 열어 두면 신청서의 입력칸과 [신청] 버튼을 가린다 */}
            <AssistantMessage message={m} onNavigate={(link) => { if (isPhone() || link.kind === 'PRIMARY') onClose(); }} />
          </div>
        ))}
        <div role="status" aria-live="polite">
          {waiting && (
            <p className="flex items-center gap-2 text-sm text-slate-500"><Spinner size="sm" /> 데이터를 확인하고 있어요…</p>
          )}
        </div>
        {failure && (
          <div role="alert" className="rounded-xl bg-rose-50 px-4 py-3 text-sm text-rose-700 break-keep">
            <p className="font-semibold">답변을 만들지 못했어요</p>
            {failure.message && <p className="mt-0.5">{failure.message}</p>}
            <button type="button" onClick={() => retry().then(openScreen)}
              className="mt-2.5 h-9 px-4 rounded-full border border-rose-600 font-semibold hover:bg-rose-100">
              다시 시도
            </button>
          </div>
        )}
      </div>

      <form onSubmit={(e) => { e.preventDefault(); submit(); }}
        className="shrink-0 px-3 pt-3 pb-[max(0.75rem,env(safe-area-inset-bottom))] border-t border-slate-200">
        <div className="flex items-end gap-2">
          <AutoGrowTextarea value={text} onChange={(e) => setText(e.target.value)} onKeyDown={onKeyDown}
            maxLength={MAX_LENGTH} maxHeight={120} aria-label="질문" placeholder="궁금한 것을 물어보세요"
            className="min-w-0 flex-1 px-3.5 py-2.5 rounded-xl border border-slate-300 text-base md:text-[15px] text-slate-900 placeholder:text-slate-400 focus:outline-none focus:border-indigo-600" />
          <button type="submit" disabled={busy || !text.trim()} aria-label="보내기"
            className="shrink-0 w-11 h-11 rounded-full bg-indigo-600 text-white flex items-center justify-center hover:bg-indigo-700 disabled:bg-slate-300">
            <svg className="w-5 h-5" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor" aria-hidden="true">
              <path strokeLinecap="round" strokeLinejoin="round" d="M12 19.5v-15m0 0l-6.75 6.75M12 4.5l6.75 6.75" />
            </svg>
          </button>
        </div>
        <p className="mt-1.5 flex justify-between gap-2 text-[11px] text-slate-500">
          <span>AI 답변은 틀릴 수 있어요. 중요한 숫자는 화면에서 확인해 주세요.</span>
          {text.length >= MAX_LENGTH - 50 && <span className="shrink-0 tabular-nums">{text.length}/{MAX_LENGTH}</span>}
        </p>
      </form>
    </section>
  );
}
