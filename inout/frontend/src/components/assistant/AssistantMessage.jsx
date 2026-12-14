import AssistantActionButtons from './AssistantActionButtons';
import AssistantDraftCard from './AssistantDraftCard';

/** 말풍선 하나. 답변이면 본문 → 초안 요약 → 화면 이동 버튼 → 확인한 내용(접힘) 순서 */
export default function AssistantMessage({ message, onNavigate }) {
  if (message.role === 'user') {
    return (
      <div className="flex justify-end">
        <p className="max-w-[85%] px-4 py-2.5 rounded-2xl rounded-br-sm bg-indigo-100 text-[15px] text-slate-900 leading-relaxed whitespace-pre-line break-words">
          {message.text}
        </p>
      </div>
    );
  }

  const checked = (message.steps || []).filter((s) => s.ok);
  return (
    <div>
      <p className="text-[15px] text-slate-900 leading-relaxed whitespace-pre-line break-words">{message.text}</p>
      {message.drafts?.map((d, i) => <AssistantDraftCard key={i} draft={d} />)}
      <AssistantActionButtons links={message.links} onNavigate={onNavigate} />
      {checked.length > 0 && (
        <details className="mt-2 text-xs text-slate-500">
          <summary className="inline-block py-1 cursor-pointer hover:text-slate-700">확인한 내용 {checked.length}건</summary>
          <ul className="mt-0.5 pl-4 list-disc space-y-0.5">
            {checked.map((s, i) => <li key={i}>{s.label}</li>)}
          </ul>
        </details>
      )}
    </div>
  );
}
