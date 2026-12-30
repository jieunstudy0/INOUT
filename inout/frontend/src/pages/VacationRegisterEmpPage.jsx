import { useEffect, useState } from 'react';
import { useLocation, useNavigate, useParams } from 'react-router-dom';
import { getLeaveDraft, saveLeaveDraft, submitLeave, submitLeaveDraft } from '../api/vacationEmpApi.js';
import { Toast } from '../utils/toast.js';
import { earliestStart, fitHalfDay, leaveDateError } from '../utils/leaveDate.js';
import { useAppBasePath } from '../utils/appPaths';
import BackButton from '../components/common/BackButton';
import Spinner from '../components/common/Spinner';
import PrefillNotice from '../components/assistant/PrefillNotice';

const LEAVE_TYPE_OPTIONS = [
  { value: 'ANNUAL',   label: '연차' },
  { value: 'HALF_DAY', label: '반차' },
  { value: 'SICK',     label: '병가' },
];

/** AI 어시스턴트가 채운 값(state.prefill)이 있으면 그 값으로 시작한다. 이 화면에서 다시 채워 달라고 해도 새 값으로 바뀌게 key를 준다 */
export default function VacationRegisterEmpPage() {
  const { key, state } = useLocation();
  const { draftId } = useParams();
  if (draftId) return <DraftForm key={draftId} draftId={draftId} />;
  return <LeaveForm key={state?.prefill ? key : 'empty'} prefill={state?.prefill} />;
}

/** 임시저장한 신청서를 불러와 이어 쓴다 (/emp/leaves/drafts/번호) */
function DraftForm({ draftId }) {
  const navigate = useNavigate();
  const [draft, setDraft] = useState(null);

  useEffect(() => {
    let alive = true;
    getLeaveDraft(draftId)
      .then((d) => { if (alive) setDraft(d); })
      .catch(() => { if (alive) navigate('/emp/leaves', { replace: true }); }); // 이미 신청했거나 지운 신청서
    return () => { alive = false; };
  }, [draftId, navigate]);

  if (!draft) return <div className="flex justify-center py-32"><Spinner size="lg" /></div>;
  const { startDate, endDate, type, reason } = draft;
  return <LeaveForm draftId={draftId} initial={{ startDate, endDate, type, reason: reason || '' }} />;
}

function LeaveForm({ prefill, draftId, initial }) {
  const navigate = useNavigate();
  const base = useAppBasePath();
  const leaveRoot = base === '/owner' ? '/owner/leaves' : '/emp/leaves';

  const [formData, setFormData] = useState(() => fitHalfDay({
    startDate: '',
    endDate: '',
    type: 'ANNUAL',
    reason: '',
    ...prefill,
    ...initial,
  }));
  const [submitting, setSubmitting] = useState(false);

  const handleChange = (e) => {
    const { name, value } = e.target;
    setFormData((prev) => fitHalfDay({ ...prev, [name]: value }));
  };

  const isValid = () => {
    if (!formData.startDate || !formData.endDate) {
      Toast.warning('시작일과 종료일을 모두 선택해주세요.');
      return false;
    }

    // 1차 방어: 백엔드 호출 전, 브라우저 단에서 기간 유효성을 먼저 확인한다.
    if (new Date(formData.startDate) > new Date(formData.endDate)) {
      Toast.warning('시작일이 종료일보다 늦을 수 없습니다. 날짜를 다시 확인해주세요.');
      return false;
    }
    return true;
  };

  const run = async (work, doneMessage) => {
    if (!isValid()) return;
    setSubmitting(true);
    try {
      await work();
      Toast.success(doneMessage);
      navigate(leaveRoot);
    } catch {
      // Toast 에러는 apiClient 인터셉터에서 처리됨
    } finally {
      setSubmitting(false);
    }
  };

  const handleSave = () => run(() => saveLeaveDraft(draftId, formData), '임시저장했습니다. 연차 관리에서 이어서 신청할 수 있습니다.');

  const handleSubmit = (e) => {
    e.preventDefault();
    const dateError = leaveDateError(formData);
    if (dateError) { Toast.warning(dateError); return; }
    run(async () => {
      if (!draftId) return submitLeave(formData);
      // 고친 내용을 먼저 저장한다. 날짜가 겹쳐 신청이 안 돼도 고친 내용은 남는다
      await saveLeaveDraft(draftId, formData);
      return submitLeaveDraft(draftId);
    }, '연차 신청이 완료되었습니다.');
  };

  return (
    <div className="max-w-3xl mx-auto space-y-6">
      {/* 상단 헤더 영역 */}
      <div className="flex items-center gap-3">
        <BackButton to={leaveRoot} />
        <div>
          <h2 className="text-2xl font-bold text-slate-800">연차 신청</h2>
          <p className="text-sm text-slate-500">
            {draftId ? '임시저장한 신청서입니다. 아직 신청되지 않았습니다.' : '사용할 연차(휴가)의 기간과 사유를 입력해주세요.'}
          </p>
        </div>
      </div>

      {prefill && <PrefillNotice action="신청하거나 임시저장하세요." />}

      {/* 신청 폼 패널 */}
      <div className="bg-white rounded-3xl border border-slate-200 shadow-sm overflow-hidden">
        <form onSubmit={handleSubmit} className="p-6 md:p-8 space-y-6">
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-6">
            <div>
              <label className="block text-sm font-bold text-slate-700 mb-2">시작일 <span className="text-rose-500">*</span></label>
              <input
                type="date"
                name="startDate"
                value={formData.startDate}
                min={earliestStart(formData.type)}
                onChange={handleChange}
                required
                className="w-full px-4 py-3 text-sm bg-slate-50 border border-slate-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40 focus:border-indigo-400 focus:bg-white transition-all"
              />
            </div>
            <div>
              <label className="block text-sm font-bold text-slate-700 mb-2">종료일 <span className="text-rose-500">*</span></label>
              <input
                type="date"
                name="endDate"
                value={formData.endDate}
                min={formData.startDate || undefined}
                onChange={handleChange}
                disabled={formData.type === 'HALF_DAY'}
                required
                className="w-full px-4 py-3 text-sm bg-slate-50 border border-slate-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40 focus:border-indigo-400 focus:bg-white transition-all"
              />
            </div>
          </div>

          <div>
            <label className="block text-sm font-bold text-slate-700 mb-2">연차 종류 <span className="text-rose-500">*</span></label>
            <select
              name="type"
              value={formData.type}
              onChange={handleChange}
              required
              className="w-full px-4 py-3 text-sm bg-slate-50 border border-slate-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40 focus:border-indigo-400 focus:bg-white transition-all"
            >
              {LEAVE_TYPE_OPTIONS.map((opt) => (
                <option key={opt.value} value={opt.value}>{opt.label}</option>
              ))}
            </select>
          </div>

          <div>
            <label className="block text-sm font-bold text-slate-700 mb-2">사유</label>
            <textarea
              name="reason"
              value={formData.reason}
              onChange={handleChange}
              rows="4"
              maxLength={500}
              placeholder="연차 신청 사유를 입력하세요. (선택)"
              className="w-full px-4 py-3 text-sm bg-slate-50 border border-slate-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40 focus:border-indigo-400 focus:bg-white transition-all resize-none"
            />
          </div>

          <div className="flex flex-wrap gap-3 pt-4 border-t border-slate-100 justify-end">
            <button type="button" onClick={() => navigate(leaveRoot)} className="px-8 py-3 text-sm font-medium bg-slate-100 text-slate-600 rounded-xl hover:bg-slate-200 transition-colors">
              취소
            </button>
            <button type="button" onClick={handleSave} disabled={submitting} className="px-8 py-3 text-sm font-bold border border-indigo-600 text-indigo-600 rounded-xl hover:bg-indigo-50 disabled:opacity-50 disabled:cursor-not-allowed transition-colors">
              임시저장
            </button>
            <button type="submit" disabled={submitting} className="px-8 py-3 text-sm font-bold bg-indigo-600 text-white rounded-xl hover:bg-indigo-700 disabled:opacity-50 disabled:cursor-not-allowed transition-colors shadow-sm">
              {submitting ? '처리 중...' : '연차 신청'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
