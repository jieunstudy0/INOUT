import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { getAdminDepositHistoryDetail } from '../../../api/adminDepositApi';
import Spinner from '../../../components/common/Spinner';
import BackButton from '../../../components/common/BackButton';
import DepositHistoryDetail from '../../../components/deposit/DepositHistoryDetail';

/** 본사 — 예치금 거래 상세 (/admin/deposit/history/:historyId). 거래 이력 목록에서 한 줄을 누르면 온다. */
export default function DepositHistoryDetailAdmPage() {
  const { historyId } = useParams();
  // 불러온 거래 번호와 결과를 함께 둔다 (다른 거래로 옮기면 번호가 달라 다시 읽는 중으로 보인다)
  const [state, setState] = useState({ id: null, detail: null });

  useEffect(() => {
    let alive = true;
    getAdminDepositHistoryDetail(historyId)
      .then((d) => { if (alive) setState({ id: historyId, detail: d }); })
      .catch(() => { if (alive) setState({ id: historyId, detail: null }); });
    return () => { alive = false; };
  }, [historyId]);

  if (state.id !== historyId) return <div className="py-20 flex justify-center"><Spinner size="lg" /></div>;
  const { detail } = state;
  if (!detail) {
    return (
      <div className="py-16 text-center space-y-3">
        <BackButton to="/admin/deposit/history" history label="거래 목록으로" />
        <p className="text-slate-600">거래를 찾을 수 없습니다.</p>
      </div>
    );
  }
  return <DepositHistoryDetail detail={detail} basePath="/admin/deposit/history" backTo="/admin/deposit/history" showStore={true} />;
}
