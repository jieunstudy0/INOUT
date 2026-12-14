import { useEffect, useRef, useState } from 'react';
import { useNavigate, useOutletContext, useSearchParams } from 'react-router-dom';
import { getOwnerDepositHistory } from '../../api/depositOwnerApi';
import { loadTossPayments, readPendingCharge } from '../../utils/tossPayments';
import { Toast } from '../../utils/toast';
import Spinner from '../../components/common/Spinner';

const won = (n) => `${Number(n || 0).toLocaleString('ko-KR')}원`;

/**
 * 점주 — 예치금 카드 충전 결제 화면 (/owner/deposit/card-pay?orderId=).
 * 왼쪽은 충전 내용, 오른쪽은 토스페이먼츠 결제위젯(결제 수단·약관). [결제하기]를 누르면 카드사 인증 화면으로 넘어갔다가
 * 성공·실패 주소(/owner/deposit/card-pay/success|fail)로 돌아온다.
 * 공개 키(clientKey)가 없으면 개발 환경의 가짜 결제라 결제창 없이 바로 성공·실패 주소로 간다.
 */
export default function OwnerCardPayPage() {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const orderId = params.get('orderId');
  const charge = orderId ? readPendingCharge(orderId) : null;
  const { refreshSummary } = useOutletContext() || {};
  const [balance, setBalance] = useState(null);
  const [ready, setReady] = useState(false);
  const [paying, setPaying] = useState(false);
  const [loadError, setLoadError] = useState('');
  const widgetsRef = useRef(null);
  const fake = charge && !charge.clientKey;

  useEffect(() => {
    getOwnerDepositHistory(0, 1).then((d) => setBalance(d?.currentBalance ?? 0)).catch(() => {});
  }, []);

  // 결제위젯 그리기 (가짜 결제면 그리지 않는다)
  // 토스는 한 화면에 결제 수단 위젯을 하나만 허용한다. 개발 모드(StrictMode)는 효과를 두 번 실행하므로,
  // 앞에서 그린 위젯을 지운(destroy) 다음에 다시 그리도록 작업을 한 줄로 잇는다 (chainRef)
  const chainRef = useRef(Promise.resolve());
  useEffect(() => {
    if (!charge || fake) return undefined;
    let alive = true;
    let rendered = [];
    const run = chainRef.current.then(async () => {
      const TossPayments = await loadTossPayments();
      const widgets = TossPayments(charge.clientKey).widgets({ customerKey: TossPayments.ANONYMOUS });
      await widgets.setAmount({ currency: 'KRW', value: charge.amount });
      rendered = await Promise.all([
        widgets.renderPaymentMethods({ selector: '#toss-payment-method', variantKey: 'DEFAULT' }),
        widgets.renderAgreement({ selector: '#toss-agreement', variantKey: 'AGREEMENT' }),
      ]);
      if (alive) {
        widgetsRef.current = widgets;
        setReady(true);
      }
    }).catch((e) => {
      if (alive) setLoadError(e?.message || '결제창을 불러오지 못했습니다.');
    });
    chainRef.current = run;
    return () => {
      alive = false;
      widgetsRef.current = null;
      chainRef.current = run
        .then(() => Promise.all(rendered.map((w) => w?.destroy?.())))
        .catch(() => { /* 이미 사라진 위젯 — 다시 그리면 된다 */ });
    };
    // 주문이 바뀔 때만 다시 그린다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orderId]);

  if (!charge) {
    return (
      <section className="max-w-md mx-auto bg-white rounded-2xl border border-slate-200 px-6 py-10 text-center space-y-4">
        <h2 className="text-xl font-normal text-slate-900">결제할 충전 주문이 없습니다</h2>
        <p className="text-sm text-slate-500 break-keep">창을 새로 열었거나 시간이 지나 주문 정보가 사라졌습니다. 충전 창에서 다시 시작해 주세요.</p>
        <button type="button" onClick={() => navigate('/owner/deposit')}
          className="px-6 h-11 rounded-full bg-indigo-600 text-white text-sm font-semibold hover:bg-indigo-700">예치금 화면으로</button>
      </section>
    );
  }

  const origin = window.location.origin;
  const pay = async () => {
    if (fake) {
      navigate(`/owner/deposit/card-pay/success?paymentKey=fake_${charge.orderId}&orderId=${charge.orderId}&amount=${charge.amount}`);
      return;
    }
    if (!widgetsRef.current) return;
    setPaying(true);
    try {
      await widgetsRef.current.requestPayment({
        orderId: charge.orderId,
        orderName: charge.orderName,
        customerName: charge.customerName,
        successUrl: `${origin}/owner/deposit/card-pay/success`,
        failUrl: `${origin}/owner/deposit/card-pay/fail`,
      });
    } catch (e) {
      // 약관에 동의하지 않았거나 결제창을 닫았을 때. 카드사 화면으로 넘어가지 않았으니 이 화면에서 다시 고르면 된다
      Toast.warning(e?.message || '결제를 시작하지 못했습니다.');
    } finally {
      setPaying(false);
      refreshSummary?.();
    }
  };

  return (
    <div className="space-y-5 max-w-5xl mx-auto">
      <div>
        <button type="button" onClick={() => navigate('/owner/deposit')} className="text-sm text-indigo-700 hover:underline">← 예치금 화면으로</button>
        <h2 className="mt-2 text-2xl font-normal text-slate-900">예치금 카드 충전</h2>
        <p className="text-sm text-slate-500 mt-1">결제 수단을 고르고 약관에 동의한 뒤 [결제하기]를 눌러 주세요.</p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-[20rem_minmax(0,1fr)] gap-6 items-start">
        <section className="bg-white rounded-2xl border border-slate-200 p-5 space-y-4 lg:sticky lg:top-24">
          <h3 className="text-base text-slate-900">충전 내용</h3>
          <dl className="rounded-xl bg-slate-50 divide-y divide-slate-200/70 text-sm">
            <Row label="충전 매장" value={charge.customerName} />
            <Row label="주문번호" value={charge.orderId} mono />
            <Row label="지금 잔액" value={balance == null ? '…' : won(balance)} />
            <Row label="결제 후 잔액" value={balance == null ? '…' : won(balance + charge.amount)} />
            {charge.requesterName && <Row label="연결된 요청" value={`${charge.requesterName} 직원 요청`} />}
          </dl>
          <div className="flex items-baseline justify-between">
            <span className="text-sm text-slate-600">결제 금액</span>
            <span className="text-2xl font-bold text-indigo-700 tabular-nums">{won(charge.amount)}</span>
          </div>
          <p className="text-xs text-slate-500 break-keep">결제가 끝나면 서버가 이 주문의 금액과 같은지 다시 확인한 뒤 예치금에 더합니다.</p>
        </section>

        <section className="bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
          {fake ? (
            <div className="rounded-xl border-2 border-dashed border-amber-300 bg-amber-50 px-5 py-8 text-center space-y-1">
              <p className="text-sm font-semibold text-amber-900">개발 환경 — 가짜 결제</p>
              <p className="text-xs text-amber-800 break-keep">토스페이먼츠 키가 설정되지 않아 결제창 없이 바로 승인합니다. 실제 돈은 나가지 않습니다.</p>
              <button type="button" onClick={() => navigate(`/owner/deposit/card-pay/success?paymentKey=fake_fail_${charge.orderId}&orderId=${charge.orderId}&amount=${charge.amount}`)}
                className="mt-2 text-xs text-amber-900 underline underline-offset-2">카드 거절 경우 보기</button>
            </div>
          ) : (
            <>
              {!ready && !loadError && <div className="flex justify-center py-10"><Spinner /></div>}
              {loadError && (
                <p className="px-4 py-3 rounded-xl bg-rose-50 text-sm text-rose-700 break-keep">{loadError} 잠시 후 새로고침해 주세요.</p>
              )}
              <div id="toss-payment-method" />
              <div id="toss-agreement" />
            </>
          )}
          <button type="button" onClick={pay} disabled={paying || (!fake && !ready)}
            className="w-full h-12 rounded-full bg-indigo-600 text-white text-sm font-semibold hover:bg-indigo-700 disabled:opacity-40">
            {paying ? '결제창 여는 중…' : `${won(charge.amount)} 결제하기`}
          </button>
          {!fake && <p className="text-xs text-slate-500 text-center">카드사 인증 화면으로 넘어갔다가 이 사이트로 돌아옵니다.</p>}
        </section>
      </div>
    </div>
  );
}

function Row({ label, value, mono }) {
  return (
    <div className="flex justify-between gap-4 px-4 py-2.5">
      <dt className="text-slate-600 shrink-0">{label}</dt>
      <dd className={`font-semibold text-slate-900 text-right break-all ${mono ? 'font-mono text-xs leading-5' : ''}`}>{value}</dd>
    </div>
  );
}
