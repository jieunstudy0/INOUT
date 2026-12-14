/** 처음 열었을 때 눌러서 바로 물을 수 있는 예시 질문 */
export default function AssistantSuggestions({ suggestions, disabled, onPick }) {
  return (
    <ul className="space-y-2">
      {suggestions.map((s) => (
        <li key={s}>
          <button type="button" disabled={disabled} onClick={() => onPick(s)}
            className="w-full min-h-11 px-4 py-2.5 rounded-xl border border-slate-200 bg-white text-left text-sm text-slate-800 hover:border-indigo-600 hover:bg-indigo-50 disabled:opacity-50">
            {s}
          </button>
        </li>
      ))}
    </ul>
  );
}
