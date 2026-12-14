import { useState } from 'react';
import ModalFrame, { ModalButtons, ModalNotes } from '../common/ModalFrame';

const OPTIONS = [
  { full: false, title: '필요한 상품만', desc: '안전재고 이하로 줄었거나, 최근 24시간 안에 사용 처리한 상품만 셉니다. 매일 아침 자동으로 만들어지는 실사표와 같습니다.' },
  { full: true, title: '전체 상품', desc: '우리 매장에 등록된 모든 상품을 셉니다. 분실되었거나 기록이 빠진 상품을 찾을 수 있어, 한 달에 한 번쯤 하는 것이 좋습니다.' },
];

/** 실사표를 만들기 전에 무엇을 셀지 고르는 창 */
export default function StockCountCreateModal({ busy, onClose, onCreate }) {
  const [full, setFull] = useState(false);
  return (
    <ModalFrame title="실사표 만들기" subtitle="이번에 셀 상품을 골라 주세요." onClose={onClose} busy={busy}
      footer={<ModalButtons onCancel={onClose} onConfirm={() => onCreate(full)} confirmLabel="만들기" busy={busy} />}>
      <div role="radiogroup" aria-label="셀 상품" className="space-y-3">
        {OPTIONS.map((o) => (
          <label key={o.title} className={`flex gap-3 rounded-xl border px-5 py-4 cursor-pointer ${full === o.full ? 'border-indigo-600 bg-indigo-50/50' : 'border-slate-300 hover:bg-slate-50'}`}>
            <input type="radio" name="count-scope" checked={full === o.full} onChange={() => setFull(o.full)} disabled={busy} className="mt-1 w-4 h-4 shrink-0 accent-indigo-600" />
            <span>
              <span className="block font-semibold text-slate-900">{o.title}</span>
              <span className="block mt-0.5 text-sm text-slate-600 break-keep">{o.desc}</span>
            </span>
          </label>
        ))}
      </div>
      {full && (
        <ModalNotes notes={[
          '세는 동안 재고가 바뀌지 않도록 영업 전이나 마감 뒤에 만들어 바로 세어 주세요.',
          '영수증이 길어 사진 한 장에 다 담기지 않으면 실재고를 화면에 직접 입력해 주세요.',
        ]} />
      )}
    </ModalFrame>
  );
}
