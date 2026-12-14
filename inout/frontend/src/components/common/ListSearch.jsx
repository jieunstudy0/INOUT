import { useState } from 'react';

const SELECT = 'h-11 px-3 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:border-indigo-600';

/**
 * 목록 위의 한 줄: 왼쪽에 건수, 오른쪽에 검색 칸 (좁은 화면에서는 두 줄).
 * 고르기 칸은 고르면 바로, 글자는 찾기를 누르면 적용된다. 적어 둔 글자는 고르기 칸을 바꿀 때도 함께 적용된다.
 *
 * @param value    지금 적용된 조건 { q, [고르기 칸 key] }. 빈 값이면 쓰지 않는 조건이다
 * @param selects  고르기 칸 [{ key, label, all: '모든 매장', options: [[값, 글자]] }]
 * @param onChange 바뀐 조건 전체를 준다
 * @param total    찾은 건수. 불러오기 전이면 null
 * @param note     건수 옆에 붙일 말
 */
export default function ListSearch({ value, onChange, placeholder, selects = [], total, note }) {
  const [text, setText] = useState(value.q);
  const [applied, setApplied] = useState(value.q);
  // 뒤로 가기처럼 밖에서 조건이 바뀌면 칸의 글자도 맞춘다
  if (applied !== value.q) {
    setApplied(value.q);
    setText(value.q);
  }
  const apply = (next) => onChange({ ...value, q: text.trim(), ...next });
  const filtered = Object.values(value).some(Boolean);
  const clear = () => {
    setText('');
    onChange(Object.fromEntries(Object.keys(value).map((k) => [k, ''])));
  };

  return (
    <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-3">
      <p className="text-sm text-slate-600" aria-live="polite">
        {total != null && <>총 <b className="text-slate-900">{total.toLocaleString()}건</b>{note}</>}
      </p>
      <form role="search" onSubmit={(e) => { e.preventDefault(); apply({}); }} className="ml-auto flex flex-wrap items-center justify-end gap-2">
        {filtered && (
          <button type="button" onClick={clear} className="h-11 px-3 text-sm font-medium text-slate-600 hover:text-slate-900 hover:underline">조건 지우기</button>
        )}
        {selects.map((s) => (
          <select key={s.key} aria-label={s.label} value={value[s.key]} onChange={(e) => apply({ [s.key]: e.target.value })} className={SELECT}>
            <option value="">{s.all}</option>
            {s.options.map(([v, label]) => <option key={v} value={v}>{label}</option>)}
          </select>
        ))}
        <input type="search" value={text} onChange={(e) => setText(e.target.value)} placeholder={placeholder} aria-label={`${placeholder}(으)로 찾기`} maxLength={50}
          style={{ width: `${Math.max(13, placeholder.length + 4)}em` }}
          className="h-11 max-w-full px-4 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:border-indigo-600" />
        <button type="submit" className="h-11 px-5 text-sm font-semibold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700">찾기</button>
      </form>
    </div>
  );
}
