import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { deleteLeaveDraft, getLeaveDrafts, submitLeaveDraft } from '../../api/vacationEmpApi';
import { confirmDialog } from '../../utils/dialog';
import { LEAVE_TYPE_LABEL } from '../../utils/leave';
import { Toast } from '../../utils/toast';

const date = (v) => new Date(`${v}T00:00:00`).toLocaleDateString('ko-KR', { year: 'numeric', month: 'numeric', day: 'numeric', weekday: 'short' });
const period = (d) => (d.startDate === d.endDate ? date(d.startDate) : `${date(d.startDate)} ~ ${date(d.endDate)}`);
/** 저장해 둔 사이 날짜가 지났는지 */
const isPast = (d) => new Date(`${d.startDate}T00:00:00`) < new Date().setHours(0, 0, 0, 0);

/** 임시저장한 연차 신청서. 없으면 아무것도 그리지 않는다. 여기서 바로 신청하거나, 눌러서 고친 뒤 신청한다 */
export default function LeaveDraftList({ onSubmitted }) {
  const navigate = useNavigate();
  const [drafts, setDrafts] = useState([]);
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => getLeaveDrafts().then(setDrafts).catch(() => {}), []);
  useEffect(() => { load(); }, [load]);

  const run = async (work, doneMessage) => {
    setBusy(true);
    try {
      await work();
      Toast.success(doneMessage);
      return true;
    } catch {
      return false; // 실패 안내는 인터셉터가 띄운다
    } finally {
      await load(); // 다른 창에서 이미 신청했거나 지웠을 수도 있다
      setBusy(false);
    }
  };

  const submit = async (d) => {
    if (!await confirmDialog('이 내용으로 연차를 신청할까요?', {
      title: '연차 신청',
      details: [
        { label: '기간', value: period(d), strong: true },
        { label: '종류', value: LEAVE_TYPE_LABEL[d.type] },
        { label: '사유', value: d.reason || '-' },
      ],
      notes: [...(isPast(d) ? ['이미 지난 날짜입니다. 날짜를 바꾸려면 취소하고 신청서를 눌러 주세요.'] : []), '신청하면 점주에게 알림이 갑니다.'],
      confirmLabel: '신청',
      danger: false,
    })) return;
    if (await run(() => submitLeaveDraft(d.draftId), '연차 신청이 완료되었습니다.')) onSubmitted();
  };

  const remove = async (d) => {
    if (!await confirmDialog('임시저장한 신청서를 삭제할까요?', { details: [{ label: '기간', value: period(d) }], confirmLabel: '삭제' })) return;
    run(() => deleteLeaveDraft(d.draftId), '임시저장한 신청서를 삭제했습니다.');
  };

  if (drafts.length === 0) return null;
  return (
    <section aria-labelledby="leave-drafts" className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
      <div className="px-5 py-3 bg-slate-50 border-b border-slate-200">
        <h3 id="leave-drafts" className="text-sm font-bold text-slate-800">임시저장한 신청서 {drafts.length}건</h3>
        <p className="text-xs text-slate-500 mt-0.5">아직 신청하지 않아 점주에게 보이지 않습니다.</p>
      </div>
      <ul className="divide-y divide-slate-100">
        {drafts.map((d) => (
          <li key={d.draftId} className="px-5 py-3 flex flex-wrap items-center gap-3">
            <button type="button" onClick={() => navigate(`/emp/leaves/drafts/${d.draftId}`)}
              className="group min-w-0 flex-1 basis-60 text-left">
              <span className="block text-sm font-semibold text-slate-800 group-hover:text-indigo-600">
                {period(d)} · {LEAVE_TYPE_LABEL[d.type]}
                {isPast(d) && <span className="ml-2 text-xs font-semibold text-rose-700">지난 날짜</span>}
              </span>
              <span className="block truncate text-xs text-slate-500 mt-0.5">{d.reason || '사유 없음'}</span>
            </button>
            <div className="flex gap-2">
              <button type="button" disabled={busy} onClick={() => remove(d)}
                className="px-4 py-2.5 text-sm font-medium rounded-xl bg-slate-100 text-slate-600 hover:bg-slate-200 disabled:opacity-50">삭제</button>
              <button type="button" disabled={busy} onClick={() => submit(d)}
                className="px-4 py-2.5 text-sm font-semibold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">신청</button>
            </div>
          </li>
        ))}
      </ul>
    </section>
  );
}
