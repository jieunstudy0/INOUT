import { useState, useEffect, useCallback } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { getEmpStoreStock, getStoreStockHistory, consumeStoreStock } from '../api/storeStockApi';
import { Toast } from '../utils/toast';
import { confirmDialog } from '../utils/dialog';
import { DEFAULT_ITEM_IMAGE } from '../utils/images';
import { formatDateTime } from '../utils/stockCount';
import StoreStockHistoryTable from '../components/stock/StoreStockHistoryTable';
import { stockBadge } from '../utils/stockStatus';
import AuthImage from '../components/common/AuthImage';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import ChangeRequestForm from '../components/request/ChangeRequestForm';
import BackButton from '../components/common/BackButton';
import { getEmpStockDetail } from '../api/stockEmpApi';
import { addToCart } from '../api/cartEmpApi';

const inputCls = 'w-full px-3 py-2.5 text-sm border border-slate-300 rounded-[10px] focus:outline-none focus:ring-2 focus:ring-indigo-500/30';
const TONE_CLS = { teal: 'bg-emerald-100 text-emerald-600', orange: 'bg-amber-100 text-amber-600', red: 'bg-rose-50 text-rose-600' };

/**
 * 매장 재고 상세 (직원, /emp/stock-use/:storeStockId) — 점주 상세와 같은 배치.
 * 사진·재고·위치·안전재고를 보고, 사용 수량을 넣어 [사용](확인 창 뒤 차감)하거나, 기록과 실제가 다르면 정정 요청을 보낸다.
 * 직원은 수량을 직접 바꿀 수 없다 (조정·위치·안전재고는 점주).
 */
export default function StockUseEmpDetailPage() {
  const { storeStockId } = useParams();
  const [stock, setStock] = useState(null);
  const [history, setHistory] = useState([]);
  const [loading, setLoading] = useState(true);
  const [qty, setQty] = useState('');
  const [memo, setMemo] = useState('');
  const [using, setUsing] = useState(false);
  const [requestOpen, setRequestOpen] = useState(false);

  const load = useCallback(() => {
    setLoading(true);
    Promise.all([getEmpStoreStock(storeStockId), getStoreStockHistory('emp', storeStockId)])
      .then(([s, h]) => {
        setStock(s);
        setHistory(h || []);
      })
      .catch(() => setStock(null))
      .finally(() => setLoading(false));
  }, [storeStockId]);

  useEffect(() => { load(); }, [load]);

  const n = Number(qty);
  const over = stock != null && n > stock.quantity;

  const step = (d) => {
    const next = Math.max(1, Math.min(stock.quantity, (Number(qty) || 0) + d));
    setQty(String(next));
  };

  const handleUse = async () => {
    if (!Number.isInteger(n) || n < 1) { Toast.warning('사용할 수량을 1개 이상 입력해 주세요.'); return; }
    if (over) { Toast.warning('매장 재고보다 많이 사용할 수 없습니다.'); return; }
    const after = stock.quantity - n;
    const ok = await confirmDialog('이 수량만큼 사용 처리할까요?', {
      title: '재고 사용 확인',
      subtitle: stock.itemName,
      details: [
        { label: '사용 수량', value: `${n.toLocaleString()}${stock.unitDescription || '개'}`, strong: true },
        { label: '매장 재고', value: `${stock.quantity.toLocaleString()} → ${after.toLocaleString()}`, tone: after <= stock.minStockLevel ? 'danger' : undefined },
        { label: '메모', value: memo.trim() || '매장 사용' },
      ],
      notes: [
        after <= stock.minStockLevel ? `사용하면 안전재고(${stock.minStockLevel}) 이하가 됩니다. 발주가 필요할 수 있습니다.` : null,
        '사용 기록은 되돌릴 수 없습니다. 잘못 기록했다면 정정 요청을 보내 주세요.',
      ],
      confirmLabel: `${n.toLocaleString()}${stock.unitDescription || '개'} 사용`,
      danger: false,
    });
    if (!ok) return;
    setUsing(true);
    try {
      await consumeStoreStock(stock.itemId, n, memo.trim() || '매장 사용');
      Toast.success('사용 처리했습니다.');
      setQty('');
      setMemo('');
      load();
    } catch {
      /* interceptor */
    } finally {
      setUsing(false);
    }
  };

  if (loading) return <div className="flex justify-center py-24"><Spinner size="lg" /></div>;
  if (!stock) return <EmptyState message="매장 재고를 찾을 수 없습니다." />;

  const badge = stockBadge(stock.quantity, stock.minStockLevel);

  return (
    <div className="space-y-8 max-w-5xl">
      <div>
        <BackButton to="/emp/stock-use" />
      </div>

      {/* 위: 사진 | 상품·재고 정보 (점주 상세와 같은 배치) */}
      <div className="grid grid-cols-1 md:grid-cols-[360px_1fr] gap-10">
        <div className="aspect-[4/3] rounded-[10px] border border-slate-200 bg-slate-50 overflow-hidden">
          <AuthImage src={stock.imageUrl} fallback={DEFAULT_ITEM_IMAGE} alt={stock.itemName} className="w-full h-full object-cover" />
        </div>
        <div>
          <p className="text-sm text-slate-500">{stock.categoryName}</p>
          <h2 className="mt-1 text-3xl font-normal text-slate-900">{stock.itemName}</h2>
          <p className="mt-4 text-3xl font-semibold text-slate-900 tabular-nums">
            {stock.quantity.toLocaleString()}<span className="text-base font-normal text-slate-500 ml-1">{stock.unitDescription || '개'}</span>
          </p>
          <p className="mt-2 flex items-center gap-2 text-sm text-slate-600">
            <span className={`px-1.5 py-0.5 rounded-[10px] text-xs ${TONE_CLS[badge.tone] || ''}`}>{badge.label}</span>
            우리 매장 재고 · 마지막 변경 {formatDateTime(stock.updatedAt)}
          </p>
          <dl className="mt-5 grid grid-cols-2 max-w-sm border-t border-slate-900 text-sm">
            <dt className="py-3 border-b border-slate-200 text-slate-500">보관 위치</dt>
            <dd className="py-3 border-b border-slate-200 text-slate-900 font-semibold">{stock.location || '미지정'}</dd>
            <dt className="py-3 border-b border-slate-200 text-slate-500">안전재고</dt>
            <dd className="py-3 border-b border-slate-200 text-slate-900 font-semibold">{stock.minStockLevel.toLocaleString()}{stock.unitDescription || '개'}</dd>
          </dl>
          {stock.description && <p className="mt-4 text-slate-700 whitespace-pre-wrap">{stock.description}</p>}
        </div>
      </div>

      {/* 가운데: 사용 처리 | 정정 요청 */}
      <section className="grid grid-cols-1 md:grid-cols-2 gap-6">
        <div className="space-y-3">
          <h3 className="text-xl font-normal text-slate-900 pb-3 border-b border-slate-900">사용 처리</h3>
          {stock.quantity > 0 ? (
            <>
              <p className="text-sm text-slate-600">쓴 만큼 기록하면 매장 재고에서 빠집니다. 본사 재고는 바뀌지 않습니다.</p>
              <div className="flex items-center gap-2">
                <button type="button" onClick={() => step(-1)} aria-label="1개 줄이기"
                  className="w-10 h-10 rounded-full border border-slate-300 text-lg text-slate-700 hover:bg-slate-50">−</button>
                <input type="number" inputMode="numeric" min="1" max={stock.quantity} value={qty} placeholder="사용 수량"
                  aria-label="사용 수량" onChange={(e) => setQty(e.target.value)}
                  className={`w-32 px-3 py-2.5 text-sm text-right border rounded-[10px] focus:outline-none focus:ring-2 ${over ? 'border-rose-400 focus:ring-rose-500/30' : 'border-slate-300 focus:ring-indigo-500/30'}`} />
                <button type="button" onClick={() => step(1)} aria-label="1개 늘리기"
                  className="w-10 h-10 rounded-full border border-slate-300 text-lg text-slate-700 hover:bg-slate-50">+</button>
                <span className="text-sm text-slate-500 whitespace-nowrap">/ {stock.quantity.toLocaleString()}{stock.unitDescription || '개'}</span>
              </div>
              {over && <p className="text-xs text-rose-600">매장 재고보다 많이 사용할 수 없습니다.</p>}
              <input maxLength={100} placeholder="메모 (선택, 예: 음료 제조)" value={memo} onChange={(e) => setMemo(e.target.value)} className={inputCls} />
              <button type="button" onClick={handleUse} disabled={using || !qty || over}
                className="px-6 py-2.5 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-40">
                {using ? '처리 중...' : '사용'}
              </button>
            </>
          ) : (
            <OutOfStockCart stock={stock} />
          )}
        </div>

        <div className="space-y-3">
          <h3 className="text-xl font-normal text-slate-900 pb-3 border-b border-slate-900">정정 요청</h3>
          <p className="text-sm text-slate-600">
            기록된 수량({stock.quantity.toLocaleString()}{stock.unitDescription || '개'})과 실제 수량이 다르면 점주에게 정정을 요청해 주세요.
            직원은 수량을 직접 바꿀 수 없습니다.
          </p>
          <button type="button" onClick={() => setRequestOpen(true)}
            className="px-5 py-2.5 text-sm rounded-full border border-indigo-600 text-indigo-600 hover:bg-indigo-50">
            정정 요청 보내기
          </button>
        </div>
      </section>

      {/* 아래: 최근 이력 (보기만) */}
      <section>
        <h3 className="text-xl font-normal text-slate-900 pb-3 border-b border-slate-900">최근 이력</h3>
        <StoreStockHistoryTable history={history} />
      </section>

      {requestOpen && (
        <ChangeRequestForm role="emp" onClose={() => setRequestOpen(false)}
          preset={{
            category: 'STOCK_CORRECTION',
            refType: 'STORE_STOCK',
            refId: stock.storeStockId,
            refLabel: `${stock.itemName} (기록 ${stock.quantity})`,
            title: `${stock.itemName} 수량 정정`,
            content: `기록은 ${stock.quantity}개인데 실제로는 __개입니다.\n이유: `,
          }} />
      )}
    </div>
  );
}

/**
 * 매장 재고가 0일 때: 왼쪽 "재고가 없습니다. 발주가 필요합니다." + 오른쪽 수량·[장바구니에 담기].
 * 본사 재고를 읽어, 본사도 품절이면 버튼을 막고, 본사 재고보다 많이 담지 못하게 한다 (본사 승인 때 반려되지 않도록).
 * 처음 수량은 안전재고만큼(없으면 1), 본사 재고를 넘지 않게.
 */
function OutOfStockCart({ stock }) {
  const navigate = useNavigate();
  const unit = stock.unitDescription || '개';
  const [hqStock, setHqStock] = useState(null);   // null = 불러오는 중
  const [qty, setQty] = useState('');
  const [adding, setAdding] = useState(false);

  useEffect(() => {
    let alive = true;
    getEmpStockDetail(stock.itemId)
      .then((d) => {
        if (!alive) return;
        const hq = d?.currentStock ?? 0;
        setHqStock(hq);
        setQty(String(Math.max(1, Math.min(stock.minStockLevel || 1, hq || 1))));
      })
      .catch(() => alive && setHqStock(0));
    return () => { alive = false; };
  }, [stock.itemId, stock.minStockLevel]);

  const n = Number(qty);
  const valid = Number.isInteger(n) && n >= 1;
  const soldOut = hqStock === 0;
  const over = hqStock != null && valid && n > hqStock;

  const add = async () => {
    if (!valid || over || soldOut) return;
    setAdding(true);
    try {
      await addToCart(stock.itemId, n);
      Toast.show(`${stock.itemName} ${n}${unit}를 장바구니에 담았습니다.`, 'success', undefined,
        { label: '장바구니 보기', onClick: () => navigate('/emp/cart') });
    } catch {
      /* 오류 문구는 인터셉터가 보여 준다 */
    } finally {
      setAdding(false);
    }
  };

  return (
    <div className="px-4 py-3 bg-rose-50 rounded-[10px] space-y-2">
      <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
        <p className="text-sm text-rose-600">재고가 없습니다. 발주가 필요합니다.</p>
        <div className="flex items-center gap-2 shrink-0">
          <input type="number" inputMode="numeric" min="1" max={hqStock ?? undefined} value={qty}
            aria-label="담을 수량" onChange={(e) => setQty(e.target.value)} disabled={soldOut || hqStock == null}
            className={`w-20 px-2 py-2 text-base sm:text-sm text-right bg-white border rounded-[10px] focus:outline-none focus:ring-2 ${
              over ? 'border-rose-400 focus:ring-rose-500/30' : 'border-slate-300 focus:ring-indigo-500/30'}`} />
          <span className="text-sm text-slate-500">{unit}</span>
          <button type="button" onClick={add} disabled={adding || !valid || over || soldOut || hqStock == null}
            className="whitespace-nowrap px-4 py-2 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-40">
            {adding ? '담는 중...' : soldOut ? '본사 품절' : '장바구니에 담기'}
          </button>
        </div>
      </div>
      {hqStock != null && (
        <p className={`text-xs text-right ${over || soldOut ? 'text-rose-600' : 'text-slate-500'}`}>
          {soldOut ? '본사 재고도 없어 지금은 담을 수 없습니다.'
            : over ? `본사 재고(${hqStock.toLocaleString()}${unit})보다 많이 담을 수 없습니다.`
            : `본사 재고 ${hqStock.toLocaleString()}${unit}`}
        </p>
      )}
    </div>
  );
}
