import { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import client, { unwrap } from '../api/apiClient';
import { Toast } from '../utils/toast';
import { isOrderOverlap, isStaleDataError } from '../utils/resultCodes';
import Spinner from '../components/common/Spinner';
import { getCart } from '../api/cartEmpApi';
import { previewEmpOrder, submitEmpOrder } from '../api/orderEmpApi';
import OrderOverlapModal from '../components/order/OrderOverlapModal';
import AiSmartOrderPanel from '../components/dashboard/AiSmartOrderPanel';
import DueDateField from '../components/order/DueDateField';
import { confirmDialog } from '../utils/dialog';
import { isDueDateValid } from '../utils/dueDate';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from '../components/common/ModalFrame';

export default function CartEmpPage() {
  const [cartData, setCartData]     = useState({ items: [], totalQuantity: 0, totalPrice: 0 });
  const [loading, setLoading]       = useState(true);
  const [updatingIds, setUpdatingIds] = useState(new Set()); 
  const [confirmOpen, setConfirmOpen] = useState(false); // 발주 전 수량·금액 확인 창
  const [submitting, setSubmitting]   = useState(false);
  const [checking, setChecking]       = useState(false); // 겹치는 발주가 있는지 확인하는 중
  const [overlaps, setOverlaps]       = useState([]);    // 같은 매장 사람이 이미 보낸 발주와 겹치는 것 (있으면 안내 창)
  const [confirmedOverlapIds, setConfirmedOverlapIds] = useState([]); // 안내를 보고도 그대로 신청하기로 한 발주
  const [selected, setSelected]       = useState(new Set()); // 삭제하려고 고른 cartId
  const [deleting, setDeleting]       = useState(false);
  const navigate = useNavigate();

  const loadCart = () => {
    setLoading(true);
    getCart()
      .then((data) => {
        const items = data?.items || [];
        // 다시 불러온 목록에 없는 항목은 선택에서 뺀다
        setSelected((prev) => new Set([...prev].filter((id) => items.some((i) => i.cartId === id))));
        setCartData({
          items,
          totalQuantity: data?.totalQuantity || 0,
          totalPrice: data?.totalPrice || 0,
        });
      })
      .catch(() => { /* interceptor */ })
      .finally(() => setLoading(false));
  };

  useEffect(() => { loadCart(); }, []);


  const handleQuantityChange = async (item, delta) => {
    const newQty = item.quantity + delta;
    if (newQty < 1) return;                    
    if (updatingIds.has(item.cartId)) return;  

    setCartData((prev) => {
      const updatedItems = prev.items.map((i) =>
        i.cartId === item.cartId
          ? { ...i, quantity: newQty, subTotal: i.unitPrice * newQty }
          : i
      );
      return {
        ...prev,
        items: updatedItems,
        totalQuantity: updatedItems.reduce((s, i) => s + i.quantity, 0),
        totalPrice:    updatedItems.reduce((s, i) => s + i.subTotal,  0),
      };
    });

    setUpdatingIds((prev) => new Set([...prev, item.cartId]));

    try {
      await unwrap(
        client.patch(`/emp/carts/${item.cartId}/quantity`, { quantity: newQty })
      );
    } catch {
      loadCart();
    } finally {
      setUpdatingIds((prev) => {
        const next = new Set(prev);
        next.delete(item.cartId);
        return next;
      });
    }
  };


  const allIds = cartData.items.map((i) => i.cartId);
  const allChecked = allIds.length > 0 && allIds.every((id) => selected.has(id));
  const someChecked = selected.size > 0 && !allChecked;

  const toggleOne = (id) => setSelected((prev) => {
    const next = new Set(prev);
    if (next.has(id)) next.delete(id); else next.add(id);
    return next;
  });
  const toggleAll = () => setSelected(allChecked ? new Set() : new Set(allIds));

  /** 한 개 삭제와 선택 삭제가 같이 쓴다. 지울 상품 이름·개수를 확인 창에 보여 준다. */
  const handleDelete = async (ids) => {
    if (ids.length === 0 || deleting) return;
    const targets = cartData.items.filter((i) => ids.includes(i.cartId));
    const isAll = ids.length === cartData.items.length;
    const ok = await confirmDialog(
      isAll ? '장바구니에 담긴 상품을 모두 삭제할까요?' : `상품 ${ids.length}개를 장바구니에서 삭제할까요?`,
      {
        title: isAll ? '장바구니 비우기' : '상품 삭제',
        details: [
          ...targets.slice(0, 5).map((i) => ({ label: i.itemName, value: `${i.quantity}개` })),
          ...(targets.length > 5 ? [{ label: `외 ${targets.length - 5}개 상품`, value: '' }] : []),
          { label: '삭제 금액', value: `${targets.reduce((s, i) => s + (i.subTotal || 0), 0).toLocaleString()}원`, strong: true },
        ],
        notes: ['삭제한 상품은 본사 상품 화면에서 다시 담을 수 있습니다.'],
        confirmLabel: isAll ? '모두 삭제' : '삭제',
        danger: true,
      });
    if (!ok) return;
    setDeleting(true);
    try {
      await unwrap(client.delete('/emp/carts/items', { data: ids }));
      Toast.success(`${ids.length}개 상품을 삭제했습니다.`);
      setSelected((prev) => new Set([...prev].filter((id) => !ids.includes(id))));
      loadCart();
    } catch {
      /* 토스트는 인터셉터가 표시 */
    } finally {
      setDeleting(false);
    }
  };

  // 수량을 바꾸는 중이면 저장이 끝난 뒤에 확인 창을 연다 (화면 숫자와 저장된 숫자가 다를 수 있어서)
  // 같은 매장 사람이 이미 보낸 발주와 겹치면 그것부터 알린다
  const openConfirm = async () => {
    if (updatingIds.size > 0) return Toast.info('수량을 저장하는 중입니다. 잠시 후 다시 눌러 주세요.');
    if (checking) return;
    setChecking(true);
    setConfirmedOverlapIds([]);
    try {
      const { overlaps: found = [] } = await previewEmpOrder(cartData.items.map((i) => i.cartId));
      if (found.length > 0) setOverlaps(found);
      else setConfirmOpen(true);
    } catch {
      /* 토스트는 인터셉터가 표시 */
    } finally {
      setChecking(false);
    }
  };

  const keepOverlaps = () => {
    setConfirmedOverlapIds(overlaps.map((o) => o.orderId));
    setOverlaps([]);
    setConfirmOpen(true);
  };

  /** 겹치는 상품만 장바구니에서 뺀다. 남은 상품은 직원이 보고 다시 신청한다. */
  const removeOverlaps = async () => {
    const itemIds = new Set(overlaps.flatMap((o) => o.lines.map((l) => l.itemId)));
    const ids = cartData.items.filter((i) => itemIds.has(i.itemId)).map((i) => i.cartId);
    setDeleting(true);
    try {
      await unwrap(client.delete('/emp/carts/items', { data: ids }));
      setOverlaps([]);
      Toast.success(ids.length === cartData.items.length
        ? '겹치는 상품을 모두 뺐습니다. 새로 신청할 상품이 없습니다.'
        : `겹치는 상품 ${ids.length}개를 뺐습니다. 남은 상품을 확인하고 다시 신청해 주세요.`);
      loadCart();
    } catch {
      /* 토스트는 인터셉터가 표시 */
    } finally {
      setDeleting(false);
    }
  };

  /** 확인 창에서 [이대로 발주 신청]을 눌렀을 때만 실제로 보낸다. */
  const handleOrder = async (dueDate) => {
    if (submitting) return;
    const ids = cartData.items.map((item) => item.cartId);
    setSubmitting(true);
    try {
      const orderId = await submitEmpOrder({ cartDetailIds: ids, deliveryDueDate: dueDate || null, confirmedOverlapOrderIds: confirmedOverlapIds });
      Toast.success('발주 기안이 등록되었습니다. 점주 승인 후 본사로 전달됩니다.');
      navigate(`/emp/orders/${orderId}`, { replace: true });
    } catch (err) {
      setConfirmOpen(false);
      // 재고가 부족하면 최신 장바구니·재고 상태를 다시 불러온다 (토스트는 인터셉터가 표시)
      if (isStaleDataError(err)) loadCart();
      // 확인 창을 보는 사이 다른 직원이 먼저 보냈으면, 무엇이 겹치는지 보여 준다
      if (isOrderOverlap(err)) openConfirm();
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="max-w-4xl mx-auto space-y-6">
      <div>
        <h2 className="text-xl font-bold text-slate-800">장바구니</h2>
        <p className="text-sm text-slate-500 mt-0.5">발주 신청을 위해 담아둔 상품 목록입니다.</p>
      </div>

      <AiSmartOrderPanel onAdded={loadCart} />

      {loading ? (
        <div className="py-20 flex justify-center"><Spinner size="lg" /></div>
      ) : cartData.items.length === 0 ? (
        <div className="bg-white rounded-2xl border border-slate-200 py-20 text-center text-slate-400">
          장바구니가 비어있습니다.
        </div>
      ) : (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden flex flex-col">

          {/* ── 전체 선택 · 선택 삭제 ── */}
          <div className="flex items-center justify-between gap-3 px-6 py-3.5 border-b border-slate-200">
            <label className="inline-flex items-center gap-2.5 cursor-pointer select-none">
              <input type="checkbox" checked={allChecked} onChange={toggleAll} aria-label="전체 선택"
                ref={(el) => { if (el) el.indeterminate = someChecked; }}
                className="w-5 h-5 rounded border-slate-300 accent-indigo-600 cursor-pointer" />
              <span className="text-sm text-slate-800">
                전체 선택 <span className="text-slate-400 tabular-nums">({selected.size}/{allIds.length})</span>
              </span>
            </label>
            <button type="button" onClick={() => handleDelete([...selected])}
              disabled={selected.size === 0 || deleting}
              className="text-sm px-3.5 py-1.5 rounded-lg border border-slate-300 text-slate-700 hover:border-rose-300 hover:text-rose-600 hover:bg-rose-50 disabled:opacity-40 disabled:pointer-events-none transition-colors">
              선택 삭제{selected.size > 0 ? ` (${selected.size})` : ''}
            </button>
          </div>

          {/* ── 상품 목록 ── */}
          <div className="p-6 space-y-5">
            {cartData.items.map((item) => {
              const isUpdating = updatingIds.has(item.cartId);
              const checked = selected.has(item.cartId);
              return (
                <div key={item.cartId}
                  className="flex items-start justify-between border-b border-slate-100 pb-5 last:border-0 last:pb-0 gap-4">

                  {/* 선택 칸 */}
                  <input type="checkbox" checked={checked} onChange={() => toggleOne(item.cartId)}
                    aria-label={`${item.itemName} 선택`}
                    className="mt-1 w-5 h-5 shrink-0 rounded border-slate-300 accent-indigo-600 cursor-pointer" />

                  {/* 상품 정보 + 수량 컨트롤 */}
                  <div className="flex-1 min-w-0">
                    <p className="font-bold text-slate-800 text-base truncate">{item.itemName}</p>
                    <p className="text-xs text-slate-400 mt-0.5">{item.unitPrice?.toLocaleString()}원 / 개</p>

                    {/* [−] 수량 [+] 컨트롤 */}
                    <div className="flex items-center gap-3 mt-2.5">
                      <div className={`inline-flex items-center rounded-xl border transition-colors ${
                        isUpdating ? 'border-indigo-300 bg-indigo-50' : 'border-slate-200 bg-white'
                      }`}>
                        <button onClick={() => handleQuantityChange(item, -1)} disabled={item.quantity <= 1 || isUpdating}
                          className="w-8 h-8 flex items-center justify-center text-slate-500 hover:bg-slate-100 rounded-l-xl disabled:opacity-30 disabled:cursor-not-allowed transition-colors">
                          <svg className="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" strokeWidth="2.5" stroke="currentColor"><path strokeLinecap="round" strokeLinejoin="round" d="M19.5 12h-15" /></svg>
                        </button>
                        <span className={`w-10 text-center text-sm font-bold select-none transition-colors ${isUpdating ? 'text-indigo-500' : 'text-slate-800'}`}>
                          {item.quantity}
                        </span>
                        <button onClick={() => handleQuantityChange(item, +1)} disabled={isUpdating}
                          className="w-8 h-8 flex items-center justify-center text-slate-500 hover:bg-slate-100 rounded-r-xl disabled:opacity-30 disabled:cursor-not-allowed transition-colors">
                          <svg className="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" strokeWidth="2.5" stroke="currentColor"><path strokeLinecap="round" strokeLinejoin="round" d="M12 4.5v15m7.5-7.5h-15" /></svg>
                        </button>
                      </div>
                      {isUpdating && <span className="text-[11px] text-indigo-400 font-medium animate-pulse">저장 중...</span>}
                    </div>
                  </div>

                  {/* 소계 + 삭제 버튼 */}
                  <div className="text-right flex flex-col items-end gap-2 shrink-0">
                    <p className={`font-extrabold text-lg transition-colors ${isUpdating ? 'text-indigo-500' : 'text-slate-800'}`}>
                      {item.subTotal?.toLocaleString()}원
                    </p>
                    <button onClick={() => handleDelete([item.cartId])} disabled={deleting}
                      className="text-xs font-semibold text-rose-500 hover:text-rose-700 bg-rose-50 hover:bg-rose-100 px-2.5 py-1 rounded-lg transition-colors">
                      삭제
                    </button>
                  </div>
                </div>
              );
            })}
          </div>

          {/* ── 합계 + 발주 버튼 ── */}
          <div className="bg-slate-50 border-t border-slate-200 p-6 flex flex-col sm:flex-row items-center justify-between gap-4">
            <div>
              <p className="text-sm text-slate-500 font-medium">
                총 주문 수량: <span className="text-slate-800 font-bold">{cartData.totalQuantity}개</span>
              </p>
              <p className="text-sm text-slate-500 font-medium mt-1">총 결제 예상 금액</p>
              <p className="text-2xl font-black text-indigo-600 leading-none mt-1">
                {cartData.totalPrice?.toLocaleString()}원
              </p>
            </div>
            <button
              onClick={openConfirm} disabled={updatingIds.size > 0 || checking}
              className="w-full sm:w-auto px-8 py-3.5 bg-indigo-600 text-white text-sm font-bold rounded-xl hover:bg-indigo-700 shadow-md shadow-indigo-200 transition-all active:scale-[0.98] disabled:opacity-50">
              {checking ? '확인하는 중...' : '발주 신청하기'}
            </button>
          </div>
        </div>
      )}

      {overlaps.length > 0 && (
        <OrderOverlapModal overlaps={overlaps} busy={deleting}
          onClose={() => setOverlaps([])} onKeep={keepOverlaps} onRemove={removeOverlaps} />
      )}
      {confirmOpen && (
        <OrderConfirmModal cart={cartData} submitting={submitting}
          onCancel={() => !submitting && setConfirmOpen(false)} onConfirm={handleOrder} />
      )}
    </div>
  );
}

/**
 * 발주 전 확인 창 — 품목별 수량·단가·금액과 총 수량·총액을 한 번 더 보여 준다.
 * 직원 발주는 기안이라 여기서 돈이 빠지지 않고, 점주가 검토·결제해야 본사로 넘어간다.
 */
function OrderConfirmModal({ cart, submitting, onCancel, onConfirm }) {
  const [dueDate, setDueDate] = useState('');
  return (
    <ModalFrame title="발주 내용 확인" subtitle="수량과 금액이 맞는지 확인해 주세요." onClose={onCancel} busy={submitting}
      footer={<ModalButtons onCancel={onCancel} onConfirm={() => onConfirm(dueDate)} busy={submitting} disabled={!isDueDateValid(dueDate)} cancelLabel="다시 확인" confirmLabel="이대로 발주 신청" />}>
      <div className="rounded-xl border border-slate-200 overflow-hidden">
        <table className="w-full text-sm">
          <thead className="bg-slate-50 text-xs text-slate-500">
            <tr>
              <th className="px-4 py-2.5 text-left font-semibold">상품</th>
              <th className="px-3 py-2.5 text-right font-semibold">수량</th>
              <th className="px-4 py-2.5 text-right font-semibold">금액</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {cart.items.map((item) => (
              <tr key={item.cartId}>
                <td className="px-4 py-3">
                  <p className="text-slate-900">{item.itemName}</p>
                  <p className="text-xs text-slate-400 mt-0.5">{item.unitPrice?.toLocaleString()}원 × {item.quantity}개</p>
                </td>
                <td className="px-3 py-3 text-right tabular-nums text-slate-900">{item.quantity}개</td>
                <td className="px-4 py-3 text-right tabular-nums font-semibold text-slate-900">{item.subTotal?.toLocaleString()}원</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <ModalSummary rows={[
        { label: `${cart.items.length}개 상품 · 총 수량`, value: `${cart.totalQuantity}개` },
        { label: '총 결제 예상 금액', value: `${cart.totalPrice?.toLocaleString()}원`, strong: true },
      ]} />
      <DueDateField value={dueDate} onChange={setDueDate} />
      <ModalNotes notes={['발주 기안으로 올라갑니다.', '예치금은 점주가 검토·결제할 때 빠집니다.']} />
    </ModalFrame>
  );
}
