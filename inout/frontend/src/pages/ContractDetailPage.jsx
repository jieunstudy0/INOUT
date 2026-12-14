import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { cancelContract, editContract, getContract, signContract } from '../api/contractApi';
import BackButton from '../components/common/BackButton';
import EmptyState from '../components/common/EmptyState';
import ModalFrame, { ModalButtons, ModalNotes } from '../components/common/ModalFrame';
import Spinner from '../components/common/Spinner';
import StepList from '../components/common/StepList';
import ContractDocument from '../components/contract/ContractDocument';
import ContractForm from '../components/contract/ContractForm';
import ContractPrintButton from '../components/contract/ContractPrintButton';
import PayAccountCard from '../components/contract/PayAccountCard';
import { ContractStatusBadge } from '../components/contract/ContractTable';
import SignModal from '../components/contract/SignModal';
import ReasonField from '../components/order/ReasonField';
import { ROLE_LABEL, toForm, toTerms } from '../utils/contract';
import { confirmDialog } from '../utils/dialog';
import { isStaleDataError } from '../utils/resultCodes';
import { formatDateTime } from '../utils/stockCount';
import { Toast } from '../utils/toast';

const card = 'rounded-2xl border border-slate-200 bg-white';
const primary = 'w-full py-2.5 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-40';
const second = 'w-full py-2.5 text-sm font-semibold rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 disabled:opacity-50';

/** 지금 무엇을 해야 하는지 (보는 사람에 맞춰) */
function noticeOf(c, role) {
  const mine = (role === 'emp' && c.status === 'WAITING_WORKER') || (role === 'owner' && c.status === 'WAITING_OWNER');
  switch (c.status) {
    case 'DRAFT': return '작성 중인 계약서입니다. 서명해서 보내기 전에는 나만 볼 수 있습니다.';
    case 'WAITING_WORKER': return mine ? '내용을 확인하고 서명해 주세요. 다르면 고쳐서 다시 보낼 수 있습니다.' : '직원이 확인하고 서명하기를 기다리고 있습니다.';
    case 'WAITING_OWNER': return mine ? '직원이 서명해 보낸 계약서입니다. 확인하고 서명하면 계약이 체결됩니다.' : '점주가 확인하고 서명하기를 기다리고 있습니다.';
    case 'SIGNED': return '두 사람이 서명해 체결된 계약서입니다. 바꿀 것이 있으면 변경 계약을 새로 만들고, 이 계약서는 그대로 남습니다.';
    case 'REPLACED': return '변경 계약이 체결되어 지난 계약이 되었습니다.';
    case 'CANCELLED': return '취소된 계약서입니다.';
    default: return null;
  }
}

const ACTION_TEXT = { SIGNED: '서명했습니다', EDITED: '내용을 고쳤습니다', REVISED: '변경 계약을 만들었습니다', COMPLETED: '계약이 체결되었습니다', CANCELLED: '취소했습니다' };

function History({ logs }) {
  return (
    <ol className="space-y-4">
      {[...logs].reverse().map((l, i) => (
        <li key={`${l.createdAt}-${l.action}-${i}`} className="text-sm">
          <p className="text-slate-800"><b>{ROLE_LABEL[l.actorRole]} {l.actorName}</b> {l.action === 'COMPLETED' ? '님의 서명으로 ' : '님이 '}{ACTION_TEXT[l.action]}</p>
          <p className="text-xs text-slate-500">{formatDateTime(l.createdAt)}</p>
          {l.reason && <p className="mt-1 text-slate-700">이유: {l.reason}</p>}
          {l.changes.length > 0 && <ul className="mt-1 rounded-lg bg-slate-50 px-3 py-2 space-y-1 text-xs text-slate-700">{l.changes.map((x) => <li key={x} className="break-words">{x}</li>)}</ul>}
        </li>
      ))}
    </ol>
  );
}

/** 이유를 적는 창: 고쳐서 보내기, 취소 */
function ReasonModal({ title, label, placeholder, notes, confirmLabel, danger, busy, onClose, onConfirm }) {
  const [reason, setReason] = useState('');
  return (
    <ModalFrame title={title} onClose={onClose} busy={busy}
      footer={<ModalButtons onCancel={onClose} onConfirm={() => onConfirm(reason.trim())} busy={busy} danger={danger} disabled={!reason.trim()} confirmLabel={confirmLabel} />}>
      <ReasonField label={label} placeholder={placeholder} value={reason} onChange={setReason} />
      <ModalNotes notes={notes} />
    </ModalFrame>
  );
}

/**
 * 근로계약서 상세 (직원·점주·본사 공용). 직원은 쓰고 서명하고, 점주는 고치고 서명하고, 본사는 고치기만 한다.
 * 무엇을 할 수 있는지는 서버가 준 canEdit·canSign·canCancel을 따른다.
 */
export default function ContractDetailPage({ role }) {
  const { id } = useParams();
  const navigate = useNavigate();
  const [c, setC] = useState(null);
  const [failed, setFailed] = useState(false);
  const [form, setForm] = useState(null);      // 고치는 중이면 입력값, 아니면 null
  const [checked, setChecked] = useState(false);   // 보내려고 해 본 뒤에만 빨간 안내를 보여 준다
  const [modal, setModal] = useState(null);    // 'sign' | 'reason' | 'cancel'
  const [busy, setBusy] = useState(false);

  const show = useCallback((data) => {
    setC(data);
    setForm(data.status === 'DRAFT' ? toForm(data.terms) : null);
    setFailed(false);
  }, []);
  const load = useCallback(() => getContract(role, id).then(show).catch(() => setFailed(true)), [role, id, show]);
  useEffect(() => { load(); }, [load]);

  if (failed || !c) {
    return (
      <div className="max-w-6xl mx-auto space-y-4">
        <BackButton to={`/${role}/contracts`} history />
        {failed ? <div className={card}><EmptyState message="근로계약서를 찾을 수 없습니다." /></div> : <div className="py-20 flex justify-center"><Spinner size="lg" /></div>}
      </div>
    );
  }

  const draft = c.status === 'DRAFT';
  const revising = c.status === 'SIGNED';
  const saved = toForm(c.terms, role === 'emp' ? c.workerName : '');
  // 안내를 보고 고친 칸의 빨간 글은 다시 저장할 때까지 감춘다
  const problems = !form || (draft && !checked) ? [] : c.problems.filter((p) => JSON.stringify(form[p.field]) === JSON.stringify(saved[p.field]));

  const run = async (action, after) => {
    setBusy(true);
    try {
      after(await action());
    } catch (err) {
      if (isStaleDataError(err)) { setModal(null); load(); }   // 그사이 다른 사람이 고치거나 서명했다 → 바뀐 내용을 다시 보여 준다
    } finally {
      setBusy(false);
    }
  };
  const save = (reason, after) => run(() => editContract(role, c.id, { revision: c.revision, terms: toTerms(form), reason }), after);

  const saveDraft = () => save(null, (data) => { show(data); Toast.success('저장했습니다.'); });
  const saveAndSign = () => save(null, (data) => {
    show(data);
    setChecked(true);
    if (data.problems.length) { Toast.warning(`고쳐야 할 것이 ${data.problems.length}개 있습니다.`); window.scrollTo({ top: 0, behavior: 'smooth' }); } else setModal('sign');
  });
  const sendEdit = (reason) => save(reason, (data) => {
    setModal(null);
    Toast.success(revising ? '변경 계약을 만들어 보냈습니다.' : '고친 계약서를 보냈습니다. 다시 서명을 받습니다.');
    if (data.id !== c.id) navigate(`/${role}/contracts/${data.id}`); else show(data);
  });
  const sign = (signature) => run(() => signContract(role, c.id, { revision: c.revision, signature, agreed: true }), (data) => {
    setModal(null);
    show(data);
    Toast.success(data.status === 'SIGNED' ? '근로계약이 체결되었습니다.' : '서명했습니다. 상대방의 서명을 기다립니다.');
  });
  const cancel = (reason) => run(() => cancelContract(role, c.id, reason), (data) => { setModal(null); show(data); Toast.success('계약서를 취소했습니다.'); });
  const discard = async () => {
    if (!await confirmDialog('쓰던 계약서를 지울까요?', { title: '작성 취소', notes: ['아직 아무에게도 보내지 않은 계약서입니다.', '지우면 되돌릴 수 없습니다.'], confirmLabel: '지우기', danger: true })) return;
    run(() => cancelContract(role, c.id, null), () => { Toast.success('쓰던 계약서를 지웠습니다.'); navigate('/emp/contracts', { replace: true }); });
  };

  const steps = [
    { label: '직원 서명', done: !!c.workerSign, at: c.workerSign?.signedAt, note: c.workerName },
    { label: '점주 서명', done: !!c.ownerSign, at: c.ownerSign?.signedAt, note: c.ownerSign?.name || c.storeName },
    { label: '계약 체결', done: !!c.completedAt, at: c.completedAt },
  ];
  const warnings = c.warnings.length > 0 && (
    <section className="rounded-2xl border border-amber-200 bg-amber-50 px-5 py-4">
      <h3 className="text-sm font-bold text-amber-900">알아 두세요</h3>
      <ul className="mt-2 space-y-1.5 text-sm text-amber-900">{c.warnings.map((x) => <li key={x}>• {x}</li>)}</ul>
    </section>
  );

  return (
    <div className="max-w-6xl mx-auto space-y-6">
      <div className="space-y-3">
        <BackButton to={`/${role}/contracts`} history />
        <div className="flex items-center gap-3 flex-wrap">
          <h2 className="text-2xl font-bold text-slate-900">{draft ? '근로계약서 쓰기' : '근로계약서'}</h2>
          <ContractStatusBadge status={c.status} />
        </div>
        <p className="text-sm text-slate-600"><b className="text-slate-900">{c.workerName}</b><span className="mx-2 text-slate-300">|</span>{c.storeName}</p>
        <p className="rounded-xl bg-slate-100 px-5 py-4 text-sm text-slate-700">{form && !draft ? (revising ? '내용을 고치면 변경 계약이 새로 만들어집니다. 두 사람이 다시 서명할 때까지 지금 계약이 그대로 유효합니다.' : '내용을 고치면 이미 한 서명이 풀리고, 직원과 점주가 다시 서명해야 합니다.') : noticeOf(c, role)}</p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1fr)_320px] gap-6 items-start">
        <div className="min-w-0">
          {form ? <ContractForm value={form} onChange={setForm} problems={problems} minimumWage={c.minimumWage} accountEditable={role === 'emp'} />
            : <div className={`${card} shadow-sm px-5 py-8 sm:px-10 sm:py-10`}><ContractDocument contract={c} /></div>}
        </div>

        <aside className="lg:sticky lg:top-24 space-y-4">
          <section className={`${card} p-5 space-y-5`}>
            <div>
              <h3 className="mb-4 text-base font-bold text-slate-900">진행 상태</h3>
              <StepList steps={steps} closed={c.status === 'CANCELLED'} />
            </div>
            <div className="space-y-2 border-t border-slate-100 pt-5 empty:hidden">
              {draft && (
                <>
                  <button type="button" disabled={busy} onClick={saveAndSign} className={primary}>서명하고 점주에게 보내기</button>
                  <button type="button" disabled={busy} onClick={saveDraft} className={second}>임시 저장</button>
                  <button type="button" disabled={busy} onClick={discard} className="w-full py-2 text-sm text-slate-500 hover:text-rose-600">작성 취소</button>
                </>
              )}
              {!draft && form && (
                <>
                  <button type="button" disabled={busy} onClick={() => setModal('reason')} className={primary}>{revising ? '변경 계약 보내기' : '고쳐서 보내기'}</button>
                  <button type="button" disabled={busy} onClick={() => setForm(null)} className={second}>고치지 않기</button>
                </>
              )}
              {!draft && !form && (
                <>
                  {c.canSign && <button type="button" disabled={c.problems.length > 0} onClick={() => setModal('sign')} className={primary}>확인하고 서명하기</button>}
                  {c.canEdit && <button type="button" onClick={() => setForm(saved)} className={second}>{revising ? '변경 계약 만들기' : '내용 고치기'}</button>}
                  <ContractPrintButton contract={c} className={second} />
                  {c.canCancel && <button type="button" onClick={() => setModal('cancel')} className="w-full py-2 text-sm text-slate-500 hover:text-rose-600">계약서 취소</button>}
                </>
              )}
            </div>
            {c.previousId && <Link to={`/${role}/contracts/${c.previousId}`} className="block text-sm font-semibold text-indigo-700 hover:underline underline-offset-4">바뀌기 전 계약서 보기</Link>}
          </section>
          {!form && c.problems.length > 0 && (
            <section className="rounded-2xl border border-rose-200 bg-rose-50 px-5 py-4">
              <h3 className="text-sm font-bold text-rose-800">서명하기 전에 채워야 합니다</h3>
              <ul className="mt-2 space-y-1.5 text-sm text-rose-800">{c.problems.map((p) => <li key={p.message}>• {p.message}</li>)}</ul>
              <p className="mt-2 text-sm text-rose-800">{role === 'emp' ? '[내용 고치기]를 눌러 적어 주세요.' : '임금 계좌는 직원이 [내용 고치기]로 적어야 합니다.'}</p>
            </section>
          )}
          {!form && !['REPLACED', 'CANCELLED'].includes(c.status) && <PayAccountCard account={c.terms.payAccount} className={`${card} p-5`} />}
          {warnings}
          {c.logs.length > 0 && <section className={`${card} p-5`}><h3 className="mb-4 text-base font-bold text-slate-900">기록</h3><History logs={c.logs} /></section>}
          <p className="px-1 text-xs text-slate-500">고용노동부 표준근로계약서의 항목을 참고한 양식입니다. 법률 검토를 대신하지 않으니 특별한 조건이 있으면 노무사나 고용노동부(1350)에 확인해 주세요.</p>
        </aside>
      </div>

      {modal === 'sign' && <SignModal contract={c} role={role} busy={busy} onClose={() => setModal(null)} onSign={sign} />}
      {modal === 'reason' && (
        <ReasonModal title={revising ? '변경 계약 보내기' : '고친 계약서 보내기'} label="고치는 이유" placeholder="예: 근무 요일을 바꾸기로 했습니다." confirmLabel="보내기" busy={busy}
          notes={['바뀐 항목과 이유가 기록에 남고 상대방에게 알림이 갑니다.', revising ? '지금 계약서는 그대로 남고, 변경 계약에 두 사람이 서명해야 바뀝니다.' : '이미 한 서명은 풀리고 다시 서명을 받습니다.']}
          onClose={() => setModal(null)} onConfirm={sendEdit} />
      )}
      {modal === 'cancel' && (
        <ReasonModal title="계약서 취소" label="취소하는 이유" placeholder="예: 근무 조건을 다시 이야기하기로 했습니다." confirmLabel="계약서 취소" danger busy={busy}
          notes={['취소한 계약서에는 서명할 수 없고, 되돌릴 수 없습니다.', ...(c.previousId ? ['바뀌기 전 계약은 그대로 유효합니다.'] : [])]}
          onClose={() => setModal(null)} onConfirm={cancel} />
      )}
    </div>
  );
}
