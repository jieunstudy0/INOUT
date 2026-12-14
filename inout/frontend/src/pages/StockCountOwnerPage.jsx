import AuthImage from '../components/common/AuthImage';
import { useState, useEffect, useCallback } from 'react';
import {
  getOwnerStockCountSheets,
  getOwnerStockCountSheet,
  approveStockCount,
  rejectStockCount,
  correctStockCountToReceipt,
} from '../api/stockCountApi';
import { Toast } from '../utils/toast';
import { isStaleDataError } from '../utils/resultCodes';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import FullCountBadge from '../components/stock/FullCountBadge';
import StatusPill from '../components/stock/StockCountStatusPill';
import { REASON_TEXT, formatDateTime } from '../utils/stockCount';
import { confirmDialog } from '../utils/dialog';

const FILTERS = [
  { value: 'SUBMITTED', label: '승인 대기' },
  { value: '', label: '전체' },
];

function signed(n) {
  if (n === null || n === undefined) return '';
  return n > 0 ? `+${n}` : String(n);
}

export default function StockCountOwnerPage() {
  const [filter, setFilter] = useState('SUBMITTED');
  const [sheets, setSheets] = useState([]);
  const [listLoading, setListLoading] = useState(true);
  const [selectedId, setSelectedId] = useState(null);
  const [sheet, setSheet] = useState(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [processing, setProcessing] = useState(false);
  const [rejectReason, setRejectReason] = useState('');
  const [correctingId, setCorrectingId] = useState(null);   // 영수증 값으로 정정 중인 줄

  const loadList = useCallback(() => {
    setListLoading(true);
    getOwnerStockCountSheets(filter)
      .then((data) => setSheets(data || []))
      .catch(() => {})
      .finally(() => setListLoading(false));
  }, [filter]);

  const loadDetail = useCallback((id) => {
    if (!id) { setSheet(null); return; }
    setDetailLoading(true);
    getOwnerStockCountSheet(id)
      .then(setSheet)
      .catch(() => {})
      .finally(() => setDetailLoading(false));
  }, []);

  useEffect(() => { loadList(); }, [loadList]);
  useEffect(() => { loadDetail(selectedId); }, [selectedId, loadDetail]);

  const refresh = () => { loadList(); loadDetail(selectedId); };

  const handleApprove = async () => {
    const changed = sheet.lines.filter((l) => l.expectedAfterApply != null && l.expectedAfterApply !== l.currentStock);
    const skipped = sheet.lines.filter((l) => l.newerCountedAt && l.diff != null).length;
    const skipNote = skipped ? `\n\n더 최근 실사로 이미 반영된 ${skipped}품목은 건너뜁니다.` : '';
    const msg = changed.length === 0
      ? `바뀌는 재고가 없습니다.${skipNote}\n\n승인하시겠습니까?`
      : `${changed.length}품목의 재고가 바뀝니다.\n` +
        changed.slice(0, 8).map((l) => `· ${l.itemName}: ${l.currentStock} → ${l.expectedAfterApply} (${signed(l.expectedAfterApply - l.currentStock)})`).join('\n') +
        (changed.length > 8 ? `\n… 외 ${changed.length - 8}품목` : '') +
        `${skipNote}\n\n승인하시겠습니까?`;
    if (!await confirmDialog(msg)) return;

    setProcessing(true);
    try {
      const result = await approveStockCount(sheet.sheetId);
      Toast.success(`재고에 반영했습니다. 증가 ${result.increasedCount} · 감소 ${result.decreasedCount} · 일치 ${result.unchangedCount}품목${result.skippedCount ? ` · 건너뜀 ${result.skippedCount}품목` : ''}${result.supersededSheetCount ? ` · 예전 실사표 ${result.supersededSheetCount}장 정리` : ''}`);
      refresh();
    } catch (err) {
      if (isStaleDataError(err)) refresh();
    } finally {
      setProcessing(false);
    }
  };

  // 영수증(AI가 확실히 읽은 값)이 직원 제출값과 다르고, 아직 정정하지 않은 줄
  const correctable = (l) => sheet && sheet.status !== 'OPEN' && sheet.photoUrl
    && l.aiCountedQty != null && l.aiConfident === true && l.countedQty != null
    && l.aiCountedQty !== l.countedQty && l.correctedFromQty == null && !l.newerCountedAt;

  /** 점주가 영수증 사진을 보고 맞다고 판단한 줄만 영수증 값으로 바꾼다. */
  const handleCorrect = async (l) => {
    const applied = sheet.status === 'APPLIED';
    const delta = l.aiCountedQty - l.countedQty;
    const unit = l.unitDescription || '개';
    const ok = await confirmDialog(`'${l.itemName}' 실재고를 영수증 값으로 바꿀까요?`, {
      title: '영수증 값으로 정정',
      subtitle: '아래 영수증 사진에서 숫자를 직접 확인한 뒤 바꿔 주세요.',
      details: [
        { label: '직원 제출', value: `${l.countedQty}${unit}` },
        { label: '영수증 (AI가 읽음)', value: `${l.aiCountedQty}${unit}`, strong: true },
        ...(applied
          ? [{ label: '지금 매장 재고', value: `${l.currentStock}${unit} → ${l.currentStock + delta}${unit} (${signed(delta)})`, tone: delta < 0 ? 'danger' : undefined }]
          : [{ label: '승인 후 예상 재고', value: `${(l.expectedAfterApply ?? 0) + delta}${unit}` }]),
      ],
      notes: applied
        ? ['이미 반영된 실사라 지금 매장 재고가 바로 바뀌고, 재고 이력에 "영수증 정정"으로 남습니다.', '한 품목은 한 번만 정정할 수 있고, 되돌리려면 [매장 재고 조정]을 이용해야 합니다.']
        : ['직원이 낸 값은 기록으로 남고, 승인하면 바꾼 값으로 반영됩니다.', '한 품목은 한 번만 정정할 수 있습니다.'],
      confirmLabel: '영수증 값으로 정정',
      cancelLabel: '다시 확인',
    });
    if (!ok) return;
    setCorrectingId(l.lineId);
    try {
      const data = await correctStockCountToReceipt(sheet.sheetId, l.lineId);
      setSheet(data);
      Toast.success(`'${l.itemName}'을(를) 영수증 값 ${l.aiCountedQty}${unit}(으)로 정정했습니다.`);
      loadList();
    } catch (err) {
      if (isStaleDataError(err)) refresh();
    } finally {
      setCorrectingId(null);
    }
  };

  const handleReject = async () => {
    const reason = rejectReason;
    if (!reason.trim()) {
      Toast.warning('반려 사유를 입력해 주세요.');
      return;
    }
    setProcessing(true);
    try {
      await rejectStockCount(sheet.sheetId, reason.trim());
      Toast.success('반려했습니다. 직원이 다시 세어 제출할 수 있습니다.');
      setRejectReason('');
      refresh();
    } catch {
      /* interceptor */
    } finally {
      setProcessing(false);
    }
  };

  const closed = sheet?.status === 'APPLIED' || sheet?.status === 'SUPERSEDED';   // 승인이 끝났거나 할 필요가 없어진 실사표

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div>
        <h2 className="text-xl font-bold text-slate-800">매장 재고 실사 승인</h2>
        <p className="text-sm text-slate-500 mt-0.5">
          직원이 제출한 실재고를 확인하고 승인하면, 출력 시점 재고와의 차이만큼 지금 매장 재고에 반영됩니다.
        </p>
      </div>

      <div className="grid grid-cols-1 xl:grid-cols-[260px_1fr] gap-5">
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden self-start">
          <div className="flex gap-1 p-2 border-b border-slate-100">
            {FILTERS.map((f) => (
              <button key={f.value} onClick={() => { setFilter(f.value); setSelectedId(null); }}
                className={`flex-1 py-1.5 text-xs font-semibold rounded-lg ${filter === f.value ? 'bg-slate-800 text-white' : 'text-slate-500 hover:bg-slate-100'}`}>
                {f.label}
              </button>
            ))}
          </div>
          {listLoading ? (
            <div className="flex justify-center py-10"><Spinner /></div>
          ) : sheets.length === 0 ? (
            <div className="p-4 text-sm text-slate-400">해당하는 실사표가 없습니다.</div>
          ) : (
            <ul className="divide-y divide-slate-100 max-h-48 xl:max-h-[70vh] overflow-y-auto">
              {sheets.map((s) => (
                <li key={s.sheetId}>
                  <button onClick={() => setSelectedId(s.sheetId)}
                    className={`w-full text-left px-4 py-3 hover:bg-slate-50 ${selectedId === s.sheetId ? 'bg-indigo-50/60' : ''}`}>
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-sm font-semibold text-slate-800 font-mono">{s.sheetCode}</span>
                      <StatusPill status={s.status} />
                    </div>
                    <div className="text-xs text-slate-500 mt-1">
                      {s.fullCount && <><FullCountBadge />{' '}</>}
                      {s.submittedByName ? `${s.submittedByName} · ${formatDateTime(s.submittedAt)}` : formatDateTime(s.createdAt)}
                      {' · '}차이 {s.mismatchCount}품목
                    </div>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>

        <div className="min-w-0">
          {detailLoading ? (
            <div className="flex justify-center py-20"><Spinner size="lg" /></div>
          ) : !sheet ? (
            <EmptyState message="왼쪽에서 실사표를 선택해 주세요." />
          ) : (
            <div className="space-y-4">
              {sheet.status === 'SUPERSEDED' && (
                <div className="px-4 py-3 rounded-xl border border-slate-300 bg-slate-50 text-sm text-slate-700 break-keep">
                  이 실사표에서 센 상품이 모두 더 나중에 낸 실사로 반영되어, {formatDateTime(sheet.reviewedAt)}에 자동으로 정리되었습니다. 이 실사표로 바뀐 재고는 없습니다.
                </div>
              )}
              {sheet.sheetCodeMatched === false && (
                <div className="px-4 py-3 rounded-xl border border-rose-200 bg-rose-50 text-sm text-rose-700">
                  AI가 읽은 사진 속 영수증 번호가 이 실사표와 다릅니다. 사진을 확인해 주세요.
                </div>
              )}

              <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
                <div className="flex flex-wrap items-center justify-between gap-2 px-5 py-3 border-b border-slate-100">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono font-bold text-slate-800 whitespace-nowrap">{sheet.sheetCode}</span>
                    <StatusPill status={sheet.status} />
                    {sheet.fullCount && <FullCountBadge />}
                    <span className="text-xs text-slate-500">
                      출력 {formatDateTime(sheet.createdAt)}
                      {sheet.submittedByName && ` · 제출 ${sheet.submittedByName} ${formatDateTime(sheet.submittedAt)}`}
                    </span>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    {sheet.photoUrl && (
                      <span className={`self-center px-2 py-1 rounded-md text-[11px] font-semibold ${sheet.receiptSource === 'ATTACHED' ? 'bg-emerald-50 text-emerald-700' : 'bg-indigo-50 text-indigo-700'}`}>
                        {sheet.receiptSource === 'ATTACHED' ? '직접 입력 · 제출 후 영수증 첨부' : '영수증 인식으로 작성'}
                      </span>
                    )}
                    {sheet.status === 'SUBMITTED' && (
                      <>
                        <input type="text" maxLength={255} value={rejectReason} onChange={(e) => setRejectReason(e.target.value)}
                          placeholder="반려 사유 (반려할 때만)"
                          className="w-44 px-3 py-2 text-xs border border-slate-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
                        <button onClick={handleReject} disabled={processing}
                          className="px-3 py-2 text-xs font-semibold rounded-lg border border-rose-200 text-rose-600 hover:bg-rose-50 disabled:opacity-50">
                          반려
                        </button>
                        <button onClick={handleApprove} disabled={processing}
                          className="px-4 py-2 text-xs font-bold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
                          {processing ? '처리 중...' : '승인하고 재고 반영'}
                        </button>
                      </>
                    )}
                  </div>
                </div>

                {/* 휴대폰에서는 번호·위치·출력 시점·AI 읽음·지금 재고를 상품명 아래에 적어, 상품명이 좁게 꺾이거나 오른쪽 칸이 잘리지 않게 한다 */}
                <div className="overflow-x-auto">
                  <table className="min-w-full divide-y divide-slate-200">
                    <thead className="bg-slate-50">
                      <tr className="text-[11px] font-semibold text-slate-500">
                        <th className="hidden sm:table-cell px-3 py-2.5 text-center w-12">No</th>
                        <th className="pl-4 pr-2 sm:px-3 py-2.5 text-left">상품명</th>
                        <th className="hidden sm:table-cell px-3 py-2.5 text-center">위치</th>
                        <th className="hidden sm:table-cell px-3 py-2.5 text-right" title="영수증을 출력할 때 기록된 매장 재고">출력 시점</th>
                        <th className="hidden sm:table-cell px-3 py-2.5 text-right">AI 읽음</th>
                        <th className="px-2 sm:px-3 py-2.5 text-right">실재고</th>
                        <th className="px-2 sm:px-3 py-2.5 text-right">차이</th>
                        <th className="hidden sm:table-cell px-3 py-2.5 text-right" title="출력 이후 수령·사용으로 바뀌었을 수 있습니다">지금 재고</th>
                        <th className="pl-2 pr-4 sm:px-3 py-2.5 text-right">
                          {closed ? '반영량' : '승인 후'}
                        </th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100">
                      {sheet.lines.map((l) => {
                        // 영수증 인식(AI_SCAN)으로 작성했는데 직원이 AI 값을 고쳐 낸 줄
                        const aiEdited = sheet.receiptSource === 'AI_SCAN' && l.correctedFromQty == null
                          && l.aiCountedQty != null && l.countedQty != null && l.aiCountedQty !== l.countedQty;
                        const negative = l.expectedAfterApply != null && l.expectedAfterApply < 0;
                        const canCorrect = correctable(l);
                        const no = String(l.lineNo).padStart(2, '0');
                        const aiRead = `${canCorrect ? '≠ ' : ''}${l.aiCountedQty ?? '-'}${l.aiCountedQty != null && !l.aiConfident ? ' (?)' : ''}`;
                        return (
                          <tr key={l.lineId} className={negative ? 'bg-rose-50' : canCorrect ? 'bg-amber-50/70' : l.correctedFromQty != null ? 'bg-emerald-50/50' : ''}>
                            <td className="hidden sm:table-cell px-3 py-2.5 text-center text-sm font-mono text-slate-500">{no}</td>
                            <td className="pl-4 pr-2 sm:px-3 py-2.5 break-keep sm:break-normal">
                              <div className="sm:hidden text-xs text-slate-500">{no}{l.location ? ` · ${l.location}` : ''}</div>
                              <div className="text-sm font-medium text-slate-800">{l.itemName}</div>
                              <div className="text-[11px] text-slate-400">{REASON_TEXT[l.reason]}</div>
                              <div className="sm:hidden text-xs text-slate-500"><span className="whitespace-nowrap">출력 시점 {l.systemQty}</span> · <span className="whitespace-nowrap">지금 {l.currentStock ?? '-'}</span></div>
                              {l.aiCountedQty != null && (
                                <div className={`sm:hidden text-xs ${canCorrect ? 'text-amber-700 font-semibold' : 'text-slate-500'}`}>AI 읽음 {aiRead}</div>
                              )}
                            </td>
                            <td className="hidden sm:table-cell px-3 py-2.5 text-center text-sm text-slate-600">{l.location || '-'}</td>
                            <td className="hidden sm:table-cell px-3 py-2.5 text-right text-sm text-slate-600">{l.systemQty}</td>
                            <td className={`hidden sm:table-cell px-3 py-2.5 text-right text-xs ${canCorrect ? 'text-amber-700 font-semibold' : 'text-slate-500'}`}>{aiRead}</td>
                            <td className="px-2 sm:px-3 py-2.5 text-right text-sm font-semibold text-slate-800">
                              {l.correctedFromQty != null && (
                                <span className="mr-1 text-xs font-normal text-slate-400 line-through" title="직원이 제출한 값">{l.correctedFromQty}</span>
                              )}
                              {l.countedQty ?? <span className="text-slate-400 font-normal">안 셈</span>}
                              {aiEdited && <span className="ml-1 text-[10px] text-indigo-600" title="직원이 AI 값을 고침">수정</span>}
                              {l.correctedFromQty != null && (
                                <div className="text-[10px] font-normal text-emerald-700 whitespace-normal break-keep sm:whitespace-nowrap" title={`${l.correctedByName} · ${formatDateTime(l.correctedAt)}`}>
                                  영수증 정정 · {l.correctedByName}
                                </div>
                              )}
                              {canCorrect && (
                                <button type="button" onClick={() => handleCorrect(l)} disabled={correctingId != null}
                                  className="mt-1 block ml-auto whitespace-normal break-keep sm:whitespace-nowrap px-2 py-1 text-[11px] font-semibold rounded-md border border-amber-400 text-amber-800 bg-white hover:bg-amber-50 disabled:opacity-50">
                                  {correctingId === l.lineId ? '정정 중...' : `영수증 값(${l.aiCountedQty})으로`}
                                </button>
                              )}
                            </td>
                            <td className={`px-2 sm:px-3 py-2.5 text-right text-sm font-semibold ${l.diff > 0 ? 'text-emerald-600' : l.diff < 0 ? 'text-rose-600' : 'text-slate-400'}`}>
                              {signed(l.diff)}
                              {l.otherCountQty !== 0 && l.diff != null && !l.newerCountedAt && (
                                <div className="text-[11px] font-normal text-slate-500 whitespace-normal break-keep sm:whitespace-nowrap">다른 실사로 이미 {signed(l.otherCountQty)}</div>
                              )}
                            </td>
                            <td className="hidden sm:table-cell px-3 py-2.5 text-right text-sm text-slate-600">{l.currentStock ?? '-'}</td>
                            <td className="pl-2 pr-4 sm:px-3 py-2.5 text-right text-sm font-semibold text-slate-800">
                              {closed ? signed(l.appliedDiff) : (l.expectedAfterApply ?? '-')}
                              {l.newerCountedAt && l.diff != null && l.appliedDiff == null && (
                                <div className="text-[11px] font-normal text-indigo-700 whitespace-normal break-keep sm:whitespace-nowrap" title={`${formatDateTime(l.newerCountedAt)}에 낸 실사`}>더 최근 실사로 반영됨</div>
                              )}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
                <div className="px-5 py-3 border-t border-slate-100 text-xs text-slate-500">
                  승인하면 줄마다 <b>(실재고 − 출력 시점 재고)</b>만큼 지금 재고를 늘리거나 줄입니다. 출력 이후의 수령·사용 기록은 그대로 유지됩니다.
                  같은 상품을 다른 실사로 이미 고쳤으면 그만큼 빼고 반영해, 같은 차이가 두 번 반영되지 않습니다.
                  더 나중에 낸 실사로 이미 반영된 상품은 건너뛰고, 센 상품이 모두 그런 실사표는 자동으로 정리됩니다.
                  빨간 줄은 반영하면 0보다 작아지는 상품이라 승인되지 않습니다.
                  {sheet.lines.some(correctable) && (
                    <> 노란 줄은 영수증 숫자가 제출값과 다른 품목입니다. 아래 영수증 사진을 보고 맞으면 [영수증 값으로]를 눌러 정정해 주세요.</>
                  )}
                </div>

                {/* 직원이 첨부한 영수증 — 세부 목록 맨 아래에 항상 보여 준다 */}
                <OwnerReceiptPanel sheet={sheet} mismatchCount={sheet.lines.filter(correctable).length} />
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

/** 실사 세부 목록 맨 아래: 직원이 남긴 영수증 사진과, AI가 읽은 값과의 대조 요약 */
function OwnerReceiptPanel({ sheet, mismatchCount }) {
  const attached = sheet.receiptSource === 'ATTACHED';
  const corrected = sheet.lines.filter((l) => l.correctedFromQty != null).length;
  return (
    <div className="border-t border-slate-200">
      <div className="flex flex-wrap items-center gap-2 px-5 py-3 bg-slate-50/60">
        <h4 className="text-sm font-semibold text-slate-800">직원이 첨부한 영수증</h4>
        {sheet.photoUrl && (
          <span className={`px-2 py-0.5 rounded-md text-[11px] font-semibold ${attached ? 'bg-emerald-50 text-emerald-700' : 'bg-indigo-50 text-indigo-700'}`}>
            {attached ? '직접 입력 · 제출 후 영수증 첨부' : '영수증 인식으로 작성'}
          </span>
        )}
        {sheet.scannedAt && <span className="text-xs text-slate-500">{formatDateTime(sheet.scannedAt)}</span>}
        {sheet.photoUrl && (
          <span className={`text-xs ${mismatchCount ? 'text-amber-700 font-semibold' : 'text-slate-500'}`}>
            {mismatchCount ? `영수증과 제출값이 다른 품목 ${mismatchCount}개` : '정정할 품목 없음'}
            {corrected ? ` · 영수증 값으로 정정 ${corrected}개` : ''}
          </span>
        )}
      </div>
      {sheet.sheetCodeMatched === false && (
        <p className="px-5 py-2 text-xs text-rose-700 bg-rose-50">사진 속 영수증 번호가 이 실사표({sheet.sheetCode})와 다릅니다. 다른 날 영수증일 수 있으니 정정하지 말고 확인해 주세요.</p>
      )}
      {sheet.photoUrl ? (
        <div className="px-5 py-4">
          <AuthImage src={sheet.photoUrl} alt={`${sheet.sheetCode} 영수증 사진`}
            className="max-h-[640px] mx-auto rounded-[10px] border border-slate-200" />
        </div>
      ) : (
        <p className="px-5 py-6 text-sm text-slate-400 text-center">직원이 첨부한 영수증 사진이 없습니다.</p>
      )}
    </div>
  );
}
