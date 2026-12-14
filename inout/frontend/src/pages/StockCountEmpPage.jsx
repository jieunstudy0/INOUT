import { useState, useEffect, useCallback, useRef } from 'react';
import {
  getStockCountSheets,
  createStockCountSheet,
  getStockCountSheet,
  scanStockCountPhoto,
  attachStockCountReceipt,
  submitStockCount,
} from '../api/stockCountApi';
import AuthImage from '../components/common/AuthImage';
import { Toast } from '../utils/toast';
import { isStaleDataError } from '../utils/resultCodes';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import FullCountBadge from '../components/stock/FullCountBadge';
import StockCountCreateModal from '../components/stock/StockCountCreateModal';
import StockCountReceipt from '../components/stock/StockCountReceipt';
import StatusPill from '../components/stock/StockCountStatusPill';
import { REASON_TEXT, formatDateTime } from '../utils/stockCount';
import { confirmDialog } from '../utils/dialog';

/** 입력칸 값(문자열) → 제출 값. 빈칸은 null(세지 않음). */
function toQty(value) {
  if (value === '' || value === null || value === undefined) return null;
  return Number(value);
}

export default function StockCountEmpPage() {
  const [sheets, setSheets] = useState([]);
  const [listLoading, setListLoading] = useState(true);
  const [selectedId, setSelectedId] = useState(null);
  const [sheet, setSheet] = useState(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [counts, setCounts] = useState({});
  const [createOpen, setCreateOpen] = useState(false);
  const [creating, setCreating] = useState(false);
  const [scanning, setScanning] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [attaching, setAttaching] = useState(false);
  const [showPhoto, setShowPhoto] = useState(false);
  const fileInputRef = useRef(null);     // [영수증 인식] — 제출 전, AI가 숫자를 채움
  const attachInputRef = useRef(null);   // [영수증 첨부] — 직접 입력해 제출한 뒤, AI는 대조만

  const loadList = useCallback(() => {
    setListLoading(true);
    return getStockCountSheets()
      .then((data) => {
        const list = data || [];
        setSheets(list);
        // 처음 들어오면 가장 최근 작성 중인 실사표를 연다.
        setSelectedId((prev) => prev ?? (list.find((s) => s.status === 'OPEN') || list[0])?.sheetId ?? null);
      })
      .catch(() => {})
      .finally(() => setListLoading(false));
  }, []);

  const applySheet = (data) => {
    setSheet(data);
    const next = {};
    data.lines.forEach((l) => {
      const v = l.countedQty ?? l.aiCountedQty;
      next[l.lineId] = v ?? '';
    });
    setCounts(next);
  };

  const loadDetail = useCallback((id) => {
    if (!id) { setSheet(null); return; }
    setDetailLoading(true);
    getStockCountSheet(id)
      .then(applySheet)
      .catch(() => {})
      .finally(() => setDetailLoading(false));
  }, []);

  useEffect(() => { loadList(); }, [loadList]);
  useEffect(() => { loadDetail(selectedId); }, [selectedId, loadDetail]);

  const handleCreate = async (full) => {
    setCreating(true);
    try {
      const id = await createStockCountSheet(full);
      setCreateOpen(false);
      Toast.success('실사표를 만들었습니다. 영수증을 출력해 주세요.');
      setSelectedId(id);
      loadList();
    } catch {
      /* interceptor */
    } finally {
      setCreating(false);
    }
  };

  const handlePhoto = async (e) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file || !sheet) return;
    setScanning(true);
    try {
      const data = await scanStockCountPhoto(sheet.sheetId, file);
      applySheet(data);
      const read = data.lines.filter((l) => l.aiCountedQty != null).length;
      const unsure = data.lines.filter((l) => l.aiCountedQty != null && !l.aiConfident).length;
      Toast.success(`AI가 ${data.lines.length}품목 중 ${read}품목을 읽었습니다.${unsure ? ` 노란 칸 ${unsure}개는 꼭 확인해 주세요.` : ''}`);
    } catch {
      /* interceptor — AI 실패 시에도 직접 입력해서 제출할 수 있다 */
    } finally {
      setScanning(false);
    }
  };

  /** 제출 후 [영수증 첨부]: 사진을 붙이고 AI가 읽은 숫자를 제출한 숫자와 대조한다 (값은 바꾸지 않음). */
  const handleAttach = async (e) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file || !sheet) return;
    setAttaching(true);
    try {
      const data = await attachStockCountReceipt(sheet.sheetId, file);
      applySheet(data);
      setShowPhoto(true);
      const diff = data.lines.filter((l) => l.countedQty != null && l.aiCountedQty != null && l.countedQty !== l.aiCountedQty).length;
      Toast.success(diff ? `영수증을 첨부했습니다. 제출한 숫자와 다른 품목 ${diff}개가 표시됩니다.` : '영수증을 첨부했습니다. AI가 읽은 숫자가 제출한 숫자와 같습니다.');
      loadList();
    } catch (err) {
      // 다른 직원이 먼저 첨부했으면 최신 상태로 다시 불러온다.
      if (isStaleDataError(err)) loadDetail(sheet.sheetId);
    } finally {
      setAttaching(false);
    }
  };

  const handleSubmit = async () => {
    const lines = sheet.lines.map((l) => ({ lineId: l.lineId, countedQty: toQty(counts[l.lineId]) }));
    const counted = lines.filter((l) => l.countedQty !== null).length;
    if (counted === 0) {
      Toast.warning('실재고를 한 개 이상 입력해 주세요.');
      return;
    }
    const diffCount = sheet.lines.filter((l) => {
      const q = toQty(counts[l.lineId]);
      return q !== null && q !== l.systemQty;
    }).length;
    const blank = lines.length - counted;
    const message = `${counted}품목을 제출합니다. (차이 ${diffCount}품목${blank ? `, 비워 둔 ${blank}품목은 반영되지 않음` : ''})\n점주가 승인하면 매장 재고에 반영됩니다.`;
    if (!await confirmDialog(message)) return;

    setSubmitting(true);
    try {
      await submitStockCount(sheet.sheetId, lines);
      Toast.success('실재고를 제출했습니다. 점주 승인 후 반영됩니다.');
      loadDetail(sheet.sheetId);
      loadList();
    } catch (err) {
      // 다른 직원이 먼저 제출했으면 최신 상태로 다시 불러온다.
      if (isStaleDataError(err)) { loadDetail(sheet.sheetId); loadList(); }
    } finally {
      setSubmitting(false);
    }
  };

  const editable = sheet?.status === 'OPEN';
  const attached = sheet?.receiptSource === 'ATTACHED';
  // 제출 뒤 영수증 대조: AI가 읽은 숫자와 제출한 숫자가 다른 줄
  const mismatchOf = (l) => attached && l.countedQty != null && l.aiCountedQty != null && l.countedQty !== l.aiCountedQty;

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-800">재고 실사</h2>
          <p className="text-sm text-slate-500 mt-0.5">
            매일 9시에 우리 매장 실사표가 준비됩니다. 영수증을 출력해 실재고를 적고, 사진을 올리면 AI가 숫자를 채워 줍니다.
          </p>
        </div>
        <button onClick={() => setCreateOpen(true)}
          className="px-4 py-2.5 text-sm font-semibold bg-slate-800 text-white rounded-xl hover:bg-slate-900">
          지금 실사표 만들기
        </button>
      </div>
      {createOpen && <StockCountCreateModal busy={creating} onClose={() => setCreateOpen(false)} onCreate={handleCreate} />}

      <div className="grid grid-cols-1 xl:grid-cols-[260px_1fr] gap-5">
        {/* 실사표 목록 */}
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden self-start">
          <div className="px-4 py-3 border-b border-slate-100 text-xs font-semibold text-slate-500">최근 실사표</div>
          {listLoading ? (
            <div className="flex justify-center py-10"><Spinner /></div>
          ) : sheets.length === 0 ? (
            <div className="p-4 text-sm text-slate-400">아직 실사표가 없습니다.</div>
          ) : (
            <ul className="divide-y divide-slate-100 max-h-48 xl:max-h-[70vh] overflow-y-auto">
              {sheets.map((s) => (
                <li key={s.sheetId}>
                  <button onClick={() => { setSelectedId(s.sheetId); setShowPhoto(false); }}
                    className={`w-full text-left px-4 py-3 hover:bg-slate-50 ${selectedId === s.sheetId ? 'bg-indigo-50/60' : ''}`}>
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-sm font-semibold text-slate-800 font-mono">{s.sheetCode}</span>
                      <StatusPill status={s.status} />
                    </div>
                    <div className="text-xs text-slate-500 mt-1">
                      {s.fullCount && <><FullCountBadge />{' '}</>}
                      {formatDateTime(s.createdAt)} · {s.countedCount}/{s.lineCount}품목
                      {s.status === 'OPEN' && s.rejectReason ? <span className="ml-1 text-rose-600">반려됨</span> : null}
                    </div>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>

        {/* 실사표 상세 */}
        <div className="space-y-4 min-w-0">
          {detailLoading ? (
            <div className="flex justify-center py-20"><Spinner size="lg" /></div>
          ) : !sheet ? (
            <EmptyState message="실사표를 선택하거나 새로 만들어 주세요." />
          ) : (
            <>
              {editable && sheet.rejectReason && (
                <div className="px-4 py-3 rounded-xl border border-rose-200 bg-rose-50 text-sm text-rose-700">
                  <b>점주 반려:</b> {sheet.rejectReason} — 다시 세어 제출해 주세요.
                </div>
              )}
              {sheet.sheetCodeMatched === false && (
                <div className="px-4 py-3 rounded-xl border border-rose-200 bg-rose-50 text-sm text-rose-700">
                  사진 속 영수증 번호가 <b className="font-mono">{sheet.sheetCode}</b>와 다릅니다. 다른 날 영수증을 찍은 건 아닌지 확인해 주세요.
                </div>
              )}

              <div className="grid grid-cols-1 2xl:grid-cols-[1fr_auto] gap-4">
                <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden min-w-0">
                  <div className="flex flex-wrap items-center justify-between gap-2 px-5 py-3 border-b border-slate-100">
                    <div className="flex items-center gap-2">
                      <span className="font-mono font-bold text-slate-800">{sheet.sheetCode}</span>
                      <StatusPill status={sheet.status} />
                      {sheet.fullCount && <FullCountBadge />}
                    </div>
                    {editable && (
                      <div className="flex gap-2">
                        <button onClick={() => window.print()}
                          className="px-3 py-2 text-xs font-semibold rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50">
                          영수증 출력
                        </button>
                        <button onClick={() => fileInputRef.current?.click()} disabled={scanning}
                          title="적어 둔 영수증을 찍으면 AI가 실재고 칸을 채웁니다"
                          className="inline-flex items-center gap-1.5 px-3 py-2 text-xs font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
                          <SparkIcon />
                          {scanning ? 'AI가 읽는 중...' : '영수증 인식'}
                        </button>
                        <input ref={fileInputRef} type="file" accept="image/jpeg,image/png,image/webp" capture="environment"
                          className="hidden" onChange={handlePhoto} />
                      </div>
                    )}
                  </div>

                  {/* 휴대폰에서는 번호·위치·AI 읽음 칸을 상품명 아래에 적어, 상품명이 좁게 꺾이지 않게 한다 */}
                  <div className="overflow-x-auto">
                    <table className="min-w-full divide-y divide-slate-200">
                      <thead className="bg-slate-50">
                        <tr className="text-[11px] font-semibold text-slate-500">
                          <th className="hidden sm:table-cell px-3 py-2.5 text-center w-12">No</th>
                          <th className="pl-4 pr-2 sm:px-3 py-2.5 text-left">상품명</th>
                          <th className="hidden sm:table-cell px-3 py-2.5 text-center w-16">위치</th>
                          <th className="px-2 sm:px-3 py-2.5 text-right sm:w-16">기록</th>
                          <th className="hidden sm:table-cell px-3 py-2.5 text-center w-16">{attached ? '영수증 대조' : 'AI 읽음'}</th>
                          <th className="px-2 sm:px-3 py-2.5 text-center sm:w-24">실재고</th>
                          <th className="pl-1 pr-4 sm:px-3 py-2.5 text-right w-14">차이</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100">
                        {sheet.lines.map((l) => {
                          const value = editable ? counts[l.lineId] : (l.countedQty ?? '');
                          const qty = toQty(value);
                          const diff = qty === null ? null : qty - l.systemQty;
                          const unsure = l.aiCountedQty != null && !l.aiConfident;
                          const notRead = sheet.scannedAt && l.aiCountedQty == null;
                          const mismatch = mismatchOf(l);
                          const no = String(l.lineNo).padStart(2, '0');
                          const aiRead = l.aiCountedQty != null ? (
                            <span className={mismatch ? 'text-rose-600 font-semibold' : unsure ? 'text-amber-700 font-semibold' : 'text-slate-600'}
                              title={mismatch ? '영수증에서 읽은 숫자가 제출한 숫자와 다릅니다' : undefined}>
                              {mismatch ? '≠ ' : ''}{l.aiCountedQty}{unsure ? ' (?)' : ''}
                            </span>
                          ) : notRead ? <span className="text-slate-400">못 읽음</span> : null;
                          return (
                            <tr key={l.lineId} className={mismatch ? 'bg-rose-50/70' : unsure ? 'bg-amber-50/70' : ''}>
                              <td className="hidden sm:table-cell px-3 py-2.5 text-center text-sm font-mono text-slate-500">{no}</td>
                              <td className="pl-4 pr-2 sm:px-3 py-2.5 break-keep sm:break-normal">
                                <div className="sm:hidden text-xs text-slate-500">{no}{l.location ? ` · ${l.location}` : ''}</div>
                                <div className="text-sm font-medium text-slate-800">{l.itemName}</div>
                                <div className="text-[11px] text-slate-400">{REASON_TEXT[l.reason]}{l.unitDescription ? ` · ${l.unitDescription}` : ''}</div>
                                {aiRead && <div className="sm:hidden text-xs text-slate-500">{attached ? '영수증 대조' : 'AI 읽음'} {aiRead}</div>}
                              </td>
                              <td className="hidden sm:table-cell px-3 py-2.5 text-center text-sm text-slate-600 whitespace-nowrap">{l.location || '-'}</td>
                              <td className="px-2 sm:px-3 py-2.5 text-right text-sm text-slate-700">{l.systemQty}</td>
                              <td className="hidden sm:table-cell px-3 py-2.5 text-center text-xs">{aiRead ?? '-'}</td>
                              <td className="px-2 sm:px-3 py-2.5 text-center">
                                {editable ? (
                                  <input type="number" min="0" max="99999" inputMode="numeric" value={value}
                                    onChange={(e) => setCounts((prev) => ({ ...prev, [l.lineId]: e.target.value }))}
                                    placeholder="안 셈" aria-label={`${l.itemName} 실재고`}
                                    className={`w-16 px-2 py-1.5 text-base sm:text-sm text-right border rounded-lg focus:outline-none focus:ring-2 focus:ring-indigo-500/40 ${unsure ? 'border-amber-400 bg-white' : 'border-slate-300'}`} />
                                ) : (
                                  <span className="text-sm font-semibold text-slate-800">{l.countedQty ?? '-'}</span>
                                )}
                              </td>
                              <td className={`pl-1 pr-4 sm:px-3 py-2.5 text-right text-sm font-semibold ${diff > 0 ? 'text-emerald-600' : diff < 0 ? 'text-rose-600' : 'text-slate-400'}`}>
                                {diff === null ? '' : diff > 0 ? `+${diff}` : diff}
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>

                  {editable && (
                    <div className="flex items-center justify-between gap-3 px-5 py-3 border-t border-slate-100 bg-slate-50/60">
                      <p className="text-xs text-slate-500">
                        AI가 읽은 숫자는 참고용입니다. 노란 줄은 꼭 영수증과 비교해 주세요. 비워 둔 상품은 반영되지 않습니다.
                      </p>
                      <button onClick={handleSubmit} disabled={submitting}
                        className="shrink-0 px-5 py-2.5 text-sm font-bold bg-indigo-600 text-white rounded-xl hover:bg-indigo-700 disabled:opacity-50">
                        {submitting ? '제출 중...' : '실재고 제출'}
                      </button>
                    </div>
                  )}
                  {sheet.status !== 'OPEN' && (
                    <div className="px-5 py-3 border-t border-slate-100 text-xs text-slate-500">
                      {sheet.submittedByName} · {formatDateTime(sheet.submittedAt)} 제출
                      {sheet.status === 'APPLIED' && ` → ${sheet.reviewedByName} · ${formatDateTime(sheet.reviewedAt)} 반영`}
                      {sheet.status === 'SUPERSEDED' && ` → ${formatDateTime(sheet.reviewedAt)} 더 나중에 낸 실사가 승인되어 자동으로 정리됨`}
                    </div>
                  )}

                  {/* 영수증 기록 — 승인 대기·반영 완료에서 어떻게 실사했는지 남긴다 */}
                  {sheet.status !== 'OPEN' && (
                    <ReceiptRecord sheet={sheet} attached={attached} attaching={attaching} showPhoto={showPhoto}
                      mismatchCount={sheet.lines.filter(mismatchOf).length}
                      onTogglePhoto={() => setShowPhoto((v) => !v)}
                      onAttach={() => attachInputRef.current?.click()} />
                  )}
                  <input ref={attachInputRef} type="file" accept="image/jpeg,image/png,image/webp" capture="environment"
                    className="hidden" onChange={handleAttach} />
                </div>

                {/* 영수증 미리보기 (인쇄 시 이 영역만 출력) */}
                {editable && (
                  <div className="self-start">
                    <div className="text-xs font-semibold text-slate-500 mb-2">영수증 미리보기 (80mm)</div>
                    <div className="print-area inline-block bg-white shadow-sm border border-slate-200 px-[4mm]">
                      <StockCountReceipt sheet={sheet} />
                    </div>
                  </div>
                )}
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
}

/** AI 표시 (영수증 인식 버튼) */
function SparkIcon() {
  return (
    <svg className="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor" aria-hidden="true">
      <path strokeLinecap="round" strokeLinejoin="round" d="M9.813 15.904L9 18.75l-.813-2.846a4.5 4.5 0 00-3.09-3.09L2.25 12l2.846-.813a4.5 4.5 0 003.09-3.09L9 5.25l.813 2.846a4.5 4.5 0 003.09 3.09L15.75 12l-2.846.813a4.5 4.5 0 00-3.09 3.09z" />
    </svg>
  );
}

/** 클립 표시 (영수증 첨부 버튼) */
function ClipIcon() {
  return (
    <svg className="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor" aria-hidden="true">
      <path strokeLinecap="round" strokeLinejoin="round" d="M18.375 12.739l-7.693 7.693a4.5 4.5 0 01-6.364-6.364l10.94-10.94A3 3 0 1119.5 7.372L8.552 18.32m.009-.01l-.01.01m5.699-9.941l-7.81 7.81a1.5 1.5 0 002.112 2.13" />
    </svg>
  );
}

/**
 * 제출 후 영수증 기록.
 * - 사진이 있으면: [영수증 인식]으로 작성했는지 / 제출 후 [영수증 첨부]했는지 표시 + 사진 보기
 * - 사진이 없으면(직접 입력해 제출): [영수증 첨부] 버튼 — 붙이면 AI가 제출한 숫자와 대조한다
 */
function ReceiptRecord({ sheet, attached, attaching, showPhoto, mismatchCount, onTogglePhoto, onAttach }) {
  if (!sheet.photoUrl) {
    return (
      <div className="flex flex-wrap items-center justify-between gap-3 px-5 py-4 border-t border-slate-100 bg-emerald-50/40">
        <div className="min-w-0">
          <p className="text-sm font-semibold text-slate-800">직접 입력해 제출한 실사입니다</p>
          <p className="text-xs text-slate-500 mt-0.5">적어 둔 영수증을 첨부하면 기록으로 남고, AI가 제출한 숫자와 대조합니다. 제출한 숫자는 바뀌지 않습니다.</p>
        </div>
        <button type="button" onClick={onAttach} disabled={attaching}
          className="shrink-0 inline-flex items-center gap-1.5 px-4 py-2.5 text-sm font-semibold rounded-xl border border-emerald-600 text-emerald-700 bg-white hover:bg-emerald-50 disabled:opacity-50">
          <ClipIcon />
          {attaching ? 'AI가 대조하는 중...' : '영수증 첨부'}
        </button>
      </div>
    );
  }
  return (
    <div className="border-t border-slate-100">
      <div className="flex flex-wrap items-center justify-between gap-3 px-5 py-3">
        <div className="flex flex-wrap items-center gap-2 text-xs">
          {attached ? (
            <span className="inline-flex items-center gap-1 px-2 py-1 rounded-md bg-emerald-50 text-emerald-700 font-semibold"><ClipIcon />제출 후 영수증 첨부</span>
          ) : (
            <span className="inline-flex items-center gap-1 px-2 py-1 rounded-md bg-indigo-50 text-indigo-700 font-semibold"><SparkIcon />영수증 인식으로 작성</span>
          )}
          <span className="text-slate-500">{formatDateTime(sheet.scannedAt)}</span>
          {attached && (
            mismatchCount > 0
              ? <span className="text-rose-600 font-semibold">AI 대조: 제출한 숫자와 다른 품목 {mismatchCount}개</span>
              : <span className="text-slate-500">AI 대조: 읽은 숫자가 제출한 숫자와 같습니다</span>
          )}
        </div>
        <button type="button" onClick={onTogglePhoto}
          className="px-3 py-2 text-xs font-semibold rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50">
          {showPhoto ? '사진 닫기' : '영수증 사진 보기'}
        </button>
      </div>
      {showPhoto && (
        <div className="px-5 py-4 border-t border-slate-100 bg-slate-50">
          <AuthImage src={sheet.photoUrl} alt="영수증 사진" className="max-h-[480px] mx-auto rounded-[10px] border border-slate-200" />
        </div>
      )}
    </div>
  );
}
