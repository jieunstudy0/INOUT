import { useState, useEffect, useCallback, useMemo } from 'react';
import { useNavigate } from 'react-router-dom';
import { getStoreStocks, consumeStoreStock } from '../api/storeStockApi';
import { Toast } from '../utils/toast';
import { confirmDialog } from '../utils/dialog';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import ProductCard from '../components/common/ProductCard';
import { stockBadge, stockTone } from '../utils/stockStatus';

/**
 * 매장 재고 (직원) — 점주 [매장 재고 관리]와 같은 사진 카드 목록.
 * 현장에서 휴대폰으로 바로 기록할 수 있게 카드 아래에 [사용 수량 · 사용]을 둔다 (누르면 확인 창 뒤 차감).
 * 사진·이름을 누르면 상세 화면(정정 요청·최근 이력)으로 간다.
 * 소속 매장 재고에서만 차감한다. 본사 재고는 발주 승인 때만 바뀐다.
 */
export default function StockUseEmpPage() {
  const navigate = useNavigate();
  const [stocks, setStocks] = useState([]);
  const [loading, setLoading] = useState(true);
  const [keyword, setKeyword] = useState('');
  const [onlyLow, setOnlyLow] = useState(false);
  const [inputs, setInputs] = useState({});
  const [submittingId, setSubmittingId] = useState(null);

  const load = useCallback(() => {
    setLoading(true);
    getStoreStocks('emp')
      .then((data) => setStocks(data || []))
      .catch(() => {})
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => { load(); }, [load]);

  const visible = useMemo(() => {
    const k = keyword.trim();
    return stocks.filter((s) => (!onlyLow || s.low) && (!k || s.itemName.includes(k) || (s.location || '').includes(k.toUpperCase())));
  }, [stocks, keyword, onlyLow]);

  const handleUse = async (s) => {
    const qty = Number(inputs[s.storeStockId]);
    const unit = s.unitDescription || '개';
    if (!Number.isInteger(qty) || qty < 1) { Toast.warning('사용할 수량을 1개 이상 입력해 주세요.'); return; }
    if (qty > s.quantity) { Toast.warning('매장 재고보다 많이 사용할 수 없습니다.'); return; }
    const after = s.quantity - qty;
    // 버튼을 누르기 전에 무엇을 몇 개 쓰는지, 재고가 어떻게 바뀌는지 확인 창으로 한 번 더 보여 준다
    const ok = await confirmDialog('이 수량만큼 사용 처리할까요?', {
      title: '재고 사용 확인',
      subtitle: `${s.itemName}${s.location ? ` · 위치 ${s.location}` : ''}`,
      details: [
        { label: '사용 수량', value: `${qty.toLocaleString()}${unit}`, strong: true },
        { label: '매장 재고', value: `${s.quantity.toLocaleString()} → ${after.toLocaleString()}`, tone: after <= s.minStockLevel ? 'danger' : undefined },
      ],
      notes: [
        after <= s.minStockLevel ? `사용하면 안전재고(${s.minStockLevel}) 이하가 됩니다. 발주가 필요할 수 있습니다.` : null,
        '사용 기록은 되돌릴 수 없습니다. 잘못 기록했다면 상세 화면에서 정정 요청을 보내 주세요.',
      ],
      confirmLabel: `${qty.toLocaleString()}${unit} 사용`,
      danger: false,
    });
    if (!ok) return;

    setSubmittingId(s.storeStockId);
    try {
      await consumeStoreStock(s.itemId, qty, '매장 사용');
      Toast.success(`${s.itemName} ${qty}${unit} 사용 처리했습니다.`);
      setInputs((prev) => ({ ...prev, [s.storeStockId]: '' }));
      load();
    } catch {
      /* interceptor */
    } finally {
      setSubmittingId(null);
    }
  };

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-3xl font-normal text-slate-900">매장 재고</h2>
        <p className="mt-2 text-slate-600">우리 매장 재고입니다. 사용한 만큼 바로 기록하고, 수량이 다르면 상품을 눌러 정정을 요청해 주세요.</p>
      </div>

      <div className="flex flex-col sm:flex-row gap-2">
        <input type="search" value={keyword} onChange={(e) => setKeyword(e.target.value)} placeholder="상품명 또는 위치 검색"
          className="flex-1 px-4 py-2.5 text-sm bg-white border border-slate-300 rounded-[10px] focus:outline-none focus:ring-2 focus:ring-indigo-500/30" />
        <label className="flex items-center gap-2 px-3 py-2.5 text-sm bg-white border border-slate-300 rounded-[10px]">
          <input type="checkbox" checked={onlyLow} onChange={(e) => setOnlyLow(e.target.checked)} />
          부족한 것만
        </label>
      </div>

      {loading ? (
        <div className="flex justify-center py-20"><Spinner size="lg" /></div>
      ) : visible.length === 0 ? (
        <EmptyState message={stocks.length === 0
          ? '아직 매장 재고가 없습니다. 배송을 수령 확인하거나 점주가 처음 재고를 등록하면 나타납니다.'
          : '조건에 맞는 상품이 없습니다.'} />
      ) : (
        <div className="grid grid-cols-2 md:grid-cols-3 xl:grid-cols-4 gap-x-4 sm:gap-x-6 gap-y-9">
          {visible.map((s) => {
            const value = inputs[s.storeStockId] || '';
            const over = Number(value) > s.quantity;
            const busy = submittingId === s.storeStockId;
            return (
              <ProductCard key={s.storeStockId}
                imageUrl={s.imageUrl}
                name={s.itemName}
                badges={[stockBadge(s.quantity, s.minStockLevel)]}
                stock={{ value: s.quantity, unit: s.unitDescription, tone: stockTone(s.quantity, s.minStockLevel) }}
                sub={`위치 ${s.location || '미지정'} · 안전재고 ${s.minStockLevel}`}
                onClick={() => navigate(`/emp/stock-use/${s.storeStockId}`)}>
                {s.quantity > 0 ? (
                  <>
                    {/* 휴대폰(좁은 칸)에서는 수량 칸과 버튼을 위아래로, 넓은 화면에서는 한 줄로 */}
                    <div className="flex flex-col sm:flex-row gap-2">
                      <input type="number" inputMode="numeric" min="1" max={s.quantity} value={value} placeholder="사용 수량"
                        aria-label={`${s.itemName} 사용 수량`}
                        onChange={(e) => setInputs((prev) => ({ ...prev, [s.storeStockId]: e.target.value }))}
                        className={`w-full sm:flex-1 min-w-0 px-3 py-2.5 text-right text-base sm:text-sm border rounded-[10px] focus:outline-none focus:ring-2 ${over ? 'border-rose-400 focus:ring-rose-500/30' : 'border-slate-300 focus:ring-indigo-500/30'}`} />
                      <button type="button" onClick={() => handleUse(s)} disabled={busy || over || !value}
                        className="w-full sm:w-auto px-4 py-2.5 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-40">
                        {busy ? '처리 중' : '사용'}
                      </button>
                    </div>
                    {over && <p className="mt-1 text-xs text-rose-600">재고({s.quantity})보다 많습니다.</p>}
                  </>
                ) : (
                  <p className="px-3 py-2 text-center text-xs text-rose-600 bg-rose-50 rounded-[10px]">재고 없음 — 발주가 필요합니다</p>
                )}
              </ProductCard>
            );
          })}
        </div>
      )}
    </div>
  );
}
