import { useEffect, useState } from 'react';
import { getAiStockSuggestions } from '../../api/stockEmpApi';
import { addToCart } from '../../api/cartEmpApi';
import { Toast } from '../../utils/toast';
import Spinner from '../common/Spinner';

/**
 * 직원 장바구니용 스마트 발주 추천 패널
 * (우리 매장 재고 + 최근 7일 사용량 + 이미 발주한 수량으로 서버가 계산한다 — LLM 미사용)
 */
export default function AiSmartOrderPanel({ onAdded }) {
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [addingId, setAddingId] = useState(null);
  const [addingAll, setAddingAll] = useState(false);

  const load = () => {
    setLoading(true);
    getAiStockSuggestions(8)
      .then((data) => setItems(Array.isArray(data) ? data : []))
      .catch(() => setItems([]))
      .finally(() => setLoading(false));
  };

  useEffect(() => { load(); }, []);

  const addOne = async (item) => {
    if (!item?.itemId || !item?.recommendQty) return;
    setAddingId(item.itemId);
    try {
      await addToCart(item.itemId, item.recommendQty);
      Toast.success(`${item.itemName} ${item.recommendQty}개를 담았습니다.`);
      onAdded?.();
    } catch {
      /* interceptor */
    } finally {
      setAddingId(null);
    }
  };

  /**
   * 추천 품목을 하나씩 담는다. 한 품목이 실패해도 멈추지 않고 나머지를 계속 담은 뒤,
   * 담은 개수와 못 담은 품목 이름을 한 번에 알려 준다. (예전에는 첫 실패에서 멈추고, 앞에서 하나도 못 담았으면 아무 안내도 없었다)
   */
  const addAll = async () => {
    const targets = items.filter((i) => i?.itemId && i?.recommendQty > 0);
    if (targets.length === 0) return;
    setAddingAll(true);
    const failed = [];
    let ok = 0;
    try {
      for (const item of targets) {
        try {
          // silent: 품목마다 오류 알림이 쌓이지 않게 하고, 끝에 한 번만 정리해서 알린다
          await addToCart(item.itemId, item.recommendQty, { silent: true });
          ok += 1;
        } catch {
          failed.push(item.itemName);
        }
      }
    } finally {
      setAddingAll(false);
    }
    if (ok > 0) onAdded?.();
    if (failed.length === 0) {
      Toast.success(`스마트 추천 ${ok}개 품목을 장바구니에 담았습니다.`);
    } else if (ok > 0) {
      Toast.warning(`${ok}개 품목을 담았습니다. 담지 못한 품목: ${failed.join(', ')}`);
    } else {
      Toast.error(`추천 품목을 담지 못했습니다 (${failed.join(', ')}). 잠시 후 다시 시도해 주세요.`);
    }
  };

  return (
    <section className="bg-gradient-to-br from-indigo-50 via-white to-teal-50 rounded-2xl border border-indigo-100 shadow-sm overflow-hidden">
      <div className="px-5 py-4 border-b border-indigo-100/80 flex items-center justify-between gap-3 flex-wrap">
        <div>
          <h3 className="text-sm font-bold text-slate-800 flex items-center gap-2">
            <span className="inline-flex items-center justify-center w-7 h-7 rounded-lg bg-indigo-600 text-white text-xs font-bold">
              추천
            </span>
            스마트 추천
          </h3>
          <p className="text-xs text-slate-500 mt-0.5">
            우리 매장 재고와 최근 7일 사용량으로 계산했습니다. 이미 발주한 수량은 뺐습니다.
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={load}
            className="px-3 py-1.5 text-xs font-semibold rounded-lg bg-white border border-slate-200 text-slate-600 hover:bg-slate-50"
          >
            새로고침
          </button>
          <button
            type="button"
            onClick={addAll}
            disabled={addingAll || items.length === 0}
            className="px-3 py-1.5 text-xs font-bold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50"
          >
            {addingAll ? '담는 중…' : '추천 전부 담기'}
          </button>
        </div>
      </div>

      {loading ? (
        <div className="py-10 flex justify-center"><Spinner /></div>
      ) : items.length === 0 ? (
        <p className="text-sm text-center text-slate-400 py-10">현재 발주가 시급한 추천 품목이 없습니다.</p>
      ) : (
        <ul className="divide-y divide-indigo-50">
          {items.map((item) => (
            <li key={item.itemId} className="px-5 py-3.5 flex items-start justify-between gap-4">
              <div className="min-w-0 flex-1">
                <div className="flex items-center gap-2 flex-wrap">
                  <p className="text-sm font-bold text-slate-800 truncate">{item.itemName}</p>
                  <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-teal-100 text-teal-700 border border-teal-200">
                    추천 {item.recommendQty}개
                  </span>
                </div>
                <p className="text-xs text-slate-500 mt-1">
                  매장 재고 {item.currentStock?.toLocaleString('ko-KR')} · 안전재고 {item.minStockLevel?.toLocaleString('ko-KR')}
                  {item.incomingQty > 0 && ` · 받을 예정 ${item.incomingQty.toLocaleString('ko-KR')}`}
                  {item.unitPrice != null && ` · ${Number(item.unitPrice).toLocaleString('ko-KR')}원`}
                </p>
                {item.reason && (
                  <p className="text-[11px] text-indigo-600/80 mt-1 leading-snug">{item.reason}</p>
                )}
              </div>
              <button
                type="button"
                onClick={() => addOne(item)}
                disabled={addingId === item.itemId || addingAll}
                className="shrink-0 px-3 py-1.5 text-xs font-bold rounded-lg bg-white border border-indigo-200 text-indigo-700 hover:bg-indigo-50 disabled:opacity-50"
              >
                {addingId === item.itemId ? '담는 중…' : '추천 수량 담기'}
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
