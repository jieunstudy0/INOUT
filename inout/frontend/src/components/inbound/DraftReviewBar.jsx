import { useState } from 'react';
import { approveAiSuggestedItems } from '../../api/orderAdmApi';
import { confirmDialog } from '../../utils/dialog';
import { isStaleDataError } from '../../utils/resultCodes';
import { Toast } from '../../utils/toast';

const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;

/**
 * AI 입고 초안에서 고른 품목을 정한다. 결정이 모두 끝나야 공장·협력사에 요청이 나간다.
 * - 고른 품목 보내기: 고른 것은 승인, 나머지는 빼기(반려) 또는 나중에 정하기(보류)
 * - 초안 버리기: 남은 품목을 모두 반려해 닫는다
 */
export default function DraftReviewBar({ id, supplierName, production, waiting, picked, onChanged }) {
  const [busy, setBusy] = useState(false);
  const chosen = waiting.filter((i) => picked.has(i.orderDetailId));
  const rest = waiting.length - chosen.length;
  const who = production ? '공장' : '협력사';

  const submit = async (decisions, message) => {
    setBusy(true);
    try {
      await approveAiSuggestedItems(id, decisions);
      Toast.success(message);
      onChanged();
    } catch (err) {
      if (isStaleDataError(err)) onChanged();
    } finally {
      setBusy(false);
    }
  };

  const send = async (hold) => {
    if (!await confirmDialog(hold ? `고른 품목 ${chosen.length}개를 먼저 승인할까요?` : `고른 품목 ${chosen.length}개를 ${supplierName}에 요청할까요?`, {
      title: hold ? '일부만 먼저 승인' : '입고 요청 보내기',
      subtitle: `입고 요청 #${id}`,
      details: [
        { label: '승인', value: `${chosen.length}개 품목 · ${won(chosen.reduce((sum, i) => sum + (i.subTotal || 0), 0))}`, strong: true },
        ...(rest > 0 ? [{ label: hold ? '나중에 정하기' : '빼기', value: `${rest}개 품목` }] : []),
      ],
      notes: [hold ? `남은 품목을 정할 때까지 ${who}에 요청이 나가지 않습니다.` : `${who}의 답을 기다리는 [보낸 요청]으로 넘어갑니다.`],
      confirmLabel: hold ? '먼저 승인' : '보내기',
      danger: false,
    })) return;
    submit((hold ? chosen : waiting).map((i) => ({ orderDetailId: i.orderDetailId, approve: picked.has(i.orderDetailId) })),
      hold ? `${chosen.length}개를 승인했습니다. 남은 ${rest}개를 정하면 요청이 나갑니다.` : `${supplierName}에 입고를 요청했습니다. 답을 기다립니다.`);
  };

  const discard = async () => {
    if (!await confirmDialog(`남은 품목 ${waiting.length}개를 요청하지 않을까요?`, {
      title: '초안 버리기', subtitle: `입고 요청 #${id}`, notes: ['반려한 품목은 되돌릴 수 없습니다. 필요하면 새로 요청해 주세요.'], confirmLabel: '버리기', danger: true,
    })) return;
    submit(waiting.map((i) => ({ orderDetailId: i.orderDetailId, approve: false })), '남은 품목을 요청하지 않기로 했습니다.');
  };

  const second = 'w-full py-2.5 text-sm font-semibold rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 disabled:opacity-50';
  return (
    <div className="space-y-2">
      <p className="text-sm text-slate-600">
        {chosen.length === 0 ? '왼쪽에서 요청할 품목을 골라 주세요.' : <>고른 품목 <b className="text-slate-900">{chosen.length}개</b> · {won(chosen.reduce((sum, i) => sum + (i.subTotal || 0), 0))}</>}
      </p>
      <button type="button" onClick={() => send(false)} disabled={busy || chosen.length === 0}
        className="w-full py-2.5 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-40">
        {who}에 요청 보내기
      </button>
      {chosen.length > 0 && rest > 0 && <button type="button" onClick={() => send(true)} disabled={busy} className={second}>고른 것만 승인, 나머지는 나중에</button>}
      <button type="button" onClick={discard} disabled={busy} className="w-full py-2 text-sm font-semibold text-slate-500 hover:text-rose-600 disabled:opacity-50">초안 버리기</button>
    </div>
  );
}
