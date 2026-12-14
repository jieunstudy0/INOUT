import { useEffect, useState } from 'react';
import { getIssueItemOptions } from '../../api/changeRequestApi';

const field = 'border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40 bg-white text-sm';

/**
 * 잘못 온 상품 고르기: 이름으로 찾아 누르면 목록에 들어가고, 수량을 적는다.
 * value: [{ itemId, name, quantity: '1', fixed }] — fixed는 매장이 신고한 줄이라 지울 수 없다 (본사 확인에서 0으로 적는다)
 * renderNote(row): 줄 아래에 보일 글 (본사 재고 미리 보기)
 */
export default function WrongItemPicker({ value, onChange, renderNote }) {
  const [options, setOptions] = useState([]);
  const [keyword, setKeyword] = useState('');

  useEffect(() => {
    let alive = true;
    getIssueItemOptions().then((d) => { if (alive) setOptions(d || []); }).catch(() => {});
    return () => { alive = false; };
  }, []);

  const word = keyword.trim().toLowerCase();
  const found = word
    ? options.filter((o) => o.name.toLowerCase().includes(word) && !value.some((v) => v.itemId === o.itemId)).slice(0, 6) : [];
  const add = (o) => {
    onChange([...value, { itemId: o.itemId, name: o.name, quantity: '1' }]);
    setKeyword('');
  };

  return (
    <div className="space-y-2">
      {value.length > 0 && (
        <ul className="rounded-xl border border-slate-200 divide-y divide-slate-100">
          {value.map((v) => (
            <li key={v.itemId} className="px-3 py-2">
              <div className="flex items-center justify-between gap-2">
                <span className="min-w-0 text-sm text-slate-800 break-words">{v.name}</span>
                <span className="shrink-0 flex items-center gap-1">
                  <input type="number" inputMode="numeric" min={v.fixed ? 0 : 1} max="1000" value={v.quantity} aria-label={`${v.name} 잘못 온 수량`}
                    onChange={(e) => onChange(value.map((x) => (x.itemId === v.itemId ? { ...x, quantity: e.target.value } : x)))}
                    className={`${field} w-16 px-2 py-2 text-right tabular-nums`} />
                  {!v.fixed && (
                    <button type="button" aria-label={`${v.name} 빼기`} onClick={() => onChange(value.filter((x) => x.itemId !== v.itemId))}
                      className="w-9 h-9 text-slate-400 hover:text-rose-600">✕</button>
                  )}
                </span>
              </div>
              {renderNote?.(v)}
            </li>
          ))}
        </ul>
      )}
      <input type="search" value={keyword} onChange={(e) => setKeyword(e.target.value)} aria-label="잘못 온 상품 찾기"
        placeholder={value.length ? '다른 상품 더 찾기' : '잘못 온 상품 이름으로 찾기'} className={`${field} w-full px-3 py-2.5`} />
      {word && (
        <ul className="rounded-xl border border-slate-200 divide-y divide-slate-100">
          {found.length === 0 && <li className="px-3 py-2.5 text-sm text-slate-500">찾는 상품이 없습니다.</li>}
          {found.map((o) => (
            <li key={o.itemId}>
              <button type="button" onClick={() => add(o)} className="w-full px-3 py-2.5 text-left text-sm text-slate-800 hover:bg-indigo-50">
                {o.name}{o.unitDescription && <span className="text-xs text-slate-500"> · {o.unitDescription}</span>}
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
