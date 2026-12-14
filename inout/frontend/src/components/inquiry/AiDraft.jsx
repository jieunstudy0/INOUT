import { useState } from 'react';
import Spinner from '../common/Spinner';
import { Toast } from '../../utils/toast';

/** AI 답변 초안 만들기 (본사·점주 문의 상세 공통). create: 초안을 만드는 API, onDone: 만든 뒤 문의를 다시 읽기 */
export function AiDraftButton({ create, onDone }) {
  const [running, setRunning] = useState(false);

  const run = async () => {
    setRunning(true);
    try {
      await create();
      Toast.success('AI 답변 초안을 만들었습니다.');
      onDone();
    } catch {
      /* 오류 문구는 인터셉터가 보여 준다 */
    } finally {
      setRunning(false);
    }
  };

  return (
    <button type="button" onClick={run} disabled={running}
      className="flex items-center gap-1.5 px-4 py-2 text-sm font-semibold rounded-xl bg-violet-600 text-white hover:bg-violet-700 disabled:opacity-60 shadow-sm transition-all">
      {running ? <><Spinner size="sm" className="text-white" /> 초안 만드는 중…</> : 'AI 답변 초안 만들기'}
    </button>
  );
}

/** 만들어진 초안. onApply를 부르면 답변 입력칸에 옮겨 적을 뿐, 등록은 사람이 한다 */
export function AiDraftPanel({ draft, category, onApply }) {
  if (!draft) return null;
  return (
    <div className="mx-4 sm:mx-8 mb-6 rounded-2xl border border-violet-200 bg-gradient-to-br from-violet-50 to-white p-5 shadow-sm">
      <div className="flex items-start justify-between gap-3 flex-wrap mb-3">
        <div>
          <h4 className="text-sm font-bold text-violet-800 flex items-center gap-2">
            <span className="inline-flex w-6 h-6 items-center justify-center rounded-md bg-violet-600 text-white text-[10px]">AI</span>
            AI 답변 초안
          </h4>
          <p className="text-xs text-violet-500 mt-1">자동 생성된 초안입니다. 검토 후 적용하거나 수정해 사용하세요.</p>
        </div>
        <div className="flex items-center gap-2">
          {category && (
            <span className="px-2.5 py-1 rounded-full text-[11px] font-bold bg-white text-violet-700 border border-violet-200">카테고리 · {category}</span>
          )}
          <button type="button" onClick={() => { onApply(draft); Toast.success('AI 초안을 답변 입력란에 적용했습니다.'); }}
            className="px-3 py-1.5 text-xs font-bold rounded-lg bg-violet-600 text-white hover:bg-violet-700">
            AI 초안 적용
          </button>
        </div>
      </div>
      <p className="whitespace-pre-wrap break-words text-sm text-slate-700 leading-relaxed bg-white/80 border border-violet-100 rounded-xl p-4">{draft}</p>
    </div>
  );
}
