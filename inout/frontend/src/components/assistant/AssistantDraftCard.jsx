/** 어시스턴트가 저장해 둔 초안의 요약. 확정은 아래 [초안 확인] 버튼으로 간 화면에서 사람이 한다 */
export default function AssistantDraftCard({ draft }) {
  return (
    <div className="mt-2.5 rounded-xl bg-indigo-50 px-4 py-3">
      <p className="text-xs font-semibold text-indigo-600">아직 확정되지 않은 초안</p>
      <p className="mt-1 text-sm text-slate-900 leading-relaxed whitespace-pre-line break-words">{draft.summary}</p>
    </div>
  );
}
