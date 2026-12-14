import { useEffect, useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { confirmCardCharge, failCardCharge, getCardCharge } from '../../api/cardChargeApi';
import { clearPendingCharge, readPendingCharge } from '../../utils/tossPayments';
import { dispatchHeaderRefresh } from '../../utils/headerSync';
import { formatDateTime } from '../../utils/stockCount';
import Spinner from '../../components/common/Spinner';
import { ModalSummary, ModalNotes } from '../../components/common/ModalFrame';

const won = (n) => `${Number(n || 0).toLocaleString('ko-KR')}원`;

/**
 * 실패한 주문에서 카드 돈이 어떻게 됐는지. 승인 전에 실패했으면 돈이 나가지 않았고,
 * 승인 뒤 예치금에 더하지 못했으면 서버가 결제를 취소했거나(CHARGE_FAILED·AMOUNT_MISMATCH) 취소도 못 했다(CANCEL_FAILED).
 */
const MONEY_STATE = {
  CHARGE_FAILED: 'refunded',
  AMOUNT_MISMATCH: 'refunded',
  CANCEL_FAILED: 'stuck',
};

/**
 * 점주 — 카드 결제창에서 돌아오는 곳.
 *   /owner/deposit/card-pay/success?paymentKey&orderId&amount → 서버에 승인 요청 → 완료 / 실패 / 결과 모름(다시 확인)
 *   /owner/deposit/card-pay/fail?code&message&orderId          → 주문을 실패로 남기고 실패 화면
 */
export default function OwnerCardPayResultPage({ outcome }) {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const orderId = params.get('orderId');
  const paymentKey = params.get('paymentKey');
  const amount = Number(params.get('amount')) || 0;
  const pending = orderId ? readPendingCharge(orderId) : null;

  const [state, setState] = useState(outcome === 'fail' ? 'failed' : 'confirming');
  const [result, setResult] = useState(null);
  const [message, setMessage] = useState(outcome === 'fail' ? (params.get('message') || '결제를 취소했습니다.') : '');
  const [failCode, setFailCode] = useState(null);
  const started = useRef(false);

  /** 서버에 승인 요청. 화면 상태는 응답이 온 뒤에만 바꾼다 (처음 상태가 이미 '확인 중'이다) */
  const confirm = async () => {
    try {
      const r = await confirmCardCharge({ paymentKey, orderId, amount });
      setResult(r);
      setState('done');
      clearPendingCharge(orderId);
      dispatchHeaderRefresh({ role: 'OWNER' });
    } catch (err) {
      if (err?.resultCode === 'PAYMENT_GATEWAY_ERROR') {
        setMessage(err.message);
        setState('unknown');
        return;
      }
      // 실패 문구만으로는 카드 돈이 나갔는지 알 수 없다 — 서버에 남은 주문 상태로 정한다
      // (다른 창에서 이미 처리한 주문, 승인 뒤 예치금 반영에 실패해 결제를 취소한 주문 등)
      const now = await getCardCharge(orderId).catch(() => null);
      if (now?.status === 'DONE') {
        setResult(now);
        setState('done');
        return;
      }
      if (now?.status === 'CONFIRMING') {
        setMessage(err?.message || '');
        setState('unknown');
        return;
      }
      setFailCode(now?.failCode || null);
      setMessage(now?.failMessage || err?.message || '결제를 완료하지 못했습니다.');
      setState(MONEY_STATE[now?.failCode] === 'stuck' ? 'stuck' : 'failed');
    }
  };

  const reconfirm = () => {
    setState('confirming');
    confirm();
  };

  useEffect(() => {
    // 개발 모드(StrictMode)에서 두 번 실행돼도 승인 요청은 한 번만 보낸다 (서버도 두 번 충전하지 않는다)
    if (started.current || !orderId) return;
    started.current = true;
    if (outcome === 'fail') {
      failCardCharge(orderId, params.get('code'), params.get('message')).catch(() => {});
      return;
    }
    confirm();
    // 돌아온 주소로 한 번만 실행한다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const retry = () => {
    const amt = pending?.amount || amount || result?.amount || 0;
    const req = pending?.changeRequestId ? `&request=${pending.changeRequestId}` : '';
    if (orderId) clearPendingCharge(orderId);
    navigate(`/owner/deposit?charge=${amt}${req}`, { state: { requesterName: pending?.requesterName || '' } });
  };

  if (!orderId) {
    return <Shell><h2 className="text-xl font-normal text-slate-900 text-center">결제 정보가 없습니다</h2></Shell>;
  }

  if (state === 'confirming') {
    return (
      <Shell>
        <div className="py-6 text-center space-y-4">
          <div className="flex justify-center"><Spinner size="lg" /></div>
          <h2 className="text-xl font-normal text-slate-900">결제를 확인하고 있습니다</h2>
          <p className="text-sm text-slate-500 break-keep">{won(amount)} 결제가 맞는지 확인한 뒤 예치금에 더합니다.<br />창을 닫거나 새로고침하지 말아 주세요.</p>
        </div>
      </Shell>
    );
  }

  if (state === 'unknown') {
    return (
      <Shell>
        <Icon tone="warn" />
        <Title title="결제 결과를 아직 받지 못했습니다" sub={message} />
        <ModalNotes notes={['카드에서 돈이 나갔는지 결제 서비스에 다시 확인합니다. 두 번 결제되지 않습니다.', '계속 같은 안내가 나오면 주문번호를 본사에 알려 주세요.']} />
        <ModalSummary rows={[{ label: '주문번호', value: orderId }, { label: '결제 금액', value: won(amount) }]} />
        <Buttons left={{ label: '예치금 화면으로', onClick: () => navigate('/owner/deposit') }} right={{ label: '결제 다시 확인', onClick: reconfirm }} />
      </Shell>
    );
  }

  if (state === 'stuck') {
    // 카드에서는 돈이 나갔는데 예치금에도 없고 자동 취소도 못 했다 — 다시 결제하게 하면 두 번 낸다
    return (
      <Shell>
        <Icon tone="warn" />
        <Title title="결제는 됐지만 예치금에 반영하지 못했습니다" sub="자동으로 결제를 취소하지도 못했습니다. 카드에서 돈이 빠져나갔을 수 있습니다." />
        <ModalSummary rows={[
          { label: '주문번호', value: orderId, strong: true },
          { label: '결제 금액', value: won(pending?.amount || amount) },
          { label: '사유', value: message, tone: 'danger' },
        ]} />
        <ModalNotes notes={['다시 결제하지 말고, 위 주문번호를 본사에 알려 주세요. 본사가 결제를 확인해 예치금에 넣거나 결제를 취소합니다.']} />
        <Buttons right={{ label: '예치금 화면으로', onClick: () => navigate('/owner/deposit') }} />
      </Shell>
    );
  }

  if (state === 'failed') {
    const refunded = MONEY_STATE[failCode] === 'refunded';
    return (
      <Shell>
        <Icon tone="danger" />
        <Title title="결제하지 못했습니다"
          sub={refunded
            ? '결제가 승인됐지만 예치금에 반영하지 못해 결제를 취소했습니다. 예치금은 그대로입니다.'
            : '카드에서 돈이 빠져나가지 않았고, 예치금도 그대로입니다.'} />
        <ModalSummary rows={[
          { label: '결제하려던 금액', value: won(pending?.amount || amount) },
          { label: '사유', value: message, tone: 'danger' },
        ]} />
        <ModalNotes notes={[
          refunded ? '취소된 금액이 카드 명세서에 반영되기까지 카드사에 따라 며칠 걸릴 수 있습니다.' : null,
          '다른 카드로 다시 결제하거나, 계좌 입금 후 본사 승인으로 신청할 수 있습니다.',
          pending?.changeRequestId ? '직원 충전 요청은 그대로 [확인 필요]로 남습니다.' : null,
        ]} />
        <Buttons left={{ label: '닫기', onClick: () => navigate('/owner/deposit') }} right={{ label: '다시 결제하기', onClick: retry }} />
      </Shell>
    );
  }

  const r = result || {};
  return (
    <Shell>
      <Icon tone="ok" />
      <Title title={`${won(r.amount)} 충전했습니다`} sub="예치금에 바로 더해졌습니다." />
      <ModalSummary rows={[
        { label: '충전 전 잔액', value: won((r.balance || 0) - (r.amount || 0)) },
        { label: '충전 금액', value: `+${won(r.amount)}`, tone: 'ok' },
        { label: '지금 잔액', value: won(r.balance), strong: true },
      ]} />
      <ModalSummary rows={[
        { label: '결제 수단', value: [r.method, r.cardNumber].filter(Boolean).join(' ') || '-' },
        { label: '승인 일시', value: r.approvedAt ? formatDateTime(r.approvedAt) : '-' },
        { label: '주문번호', value: r.orderId },
      ]} />
      <ModalNotes notes={[
        r.linkedRequest ? '직원의 충전 요청이 [충전 완료]로 바뀌고, 직원에게 알림이 갔습니다.' : null,
        '충전 내역은 [예치금 → 거래 내역]에서 볼 수 있습니다.',
      ]} />
      <Buttons
        left={r.receiptUrl ? { label: '카드 영수증 보기', onClick: () => window.open(r.receiptUrl, '_blank', 'noopener') } : null}
        right={{ label: '예치금 화면으로', onClick: () => navigate('/owner/deposit') }} />
    </Shell>
  );
}

function Shell({ children }) {
  return <section className="max-w-lg mx-auto bg-white rounded-2xl border border-slate-200 px-6 sm:px-8 py-8 space-y-5">{children}</section>;
}

function Title({ title, sub }) {
  return (
    <div className="text-center space-y-1.5">
      <h2 className="text-2xl font-normal text-indigo-950 break-keep">{title}</h2>
      {sub && <p className="text-sm text-slate-500 break-keep">{sub}</p>}
    </div>
  );
}

function Icon({ tone }) {
  const cls = tone === 'ok' ? 'bg-indigo-600 text-white' : tone === 'warn' ? 'bg-amber-50 text-amber-600' : 'bg-rose-50 text-rose-600';
  const path = tone === 'ok' ? 'M4.5 12.75l6 6 9-13.5' : tone === 'warn' ? 'M12 9v3.75m0 3.75h.008M21 12a9 9 0 11-18 0 9 9 0 0118 0z' : 'M6 18L18 6M6 6l12 12';
  return (
    <div className={`mx-auto w-14 h-14 rounded-full flex items-center justify-center ${cls}`}>
      <svg className="w-7 h-7" fill="none" viewBox="0 0 24 24" strokeWidth="2.2" stroke="currentColor" aria-hidden="true"><path strokeLinecap="round" strokeLinejoin="round" d={path} /></svg>
    </div>
  );
}

function Buttons({ left, right }) {
  return (
    <div className={`grid gap-3 ${left ? 'grid-cols-2' : 'grid-cols-1'}`}>
      {left && (
        <button type="button" onClick={left.onClick}
          className="h-12 rounded-full border border-indigo-600 bg-white text-sm font-semibold text-indigo-600 hover:bg-indigo-50">{left.label}</button>
      )}
      <button type="button" onClick={right.onClick}
        className="h-12 rounded-full bg-indigo-600 text-sm font-semibold text-white hover:bg-indigo-700">{right.label}</button>
    </div>
  );
}
