import { useNavigate } from 'react-router-dom';
import { getEmpInquiriesToAdmin, getEmpInquiriesToOwner } from '../api/inquiryApi';
import useInquiryList from '../hooks/useInquiryList';
import ListSearch from '../components/common/ListSearch';
import Pagination from '../components/common/Pagination';
import InquiryStatusBadge from '../components/inquiry/InquiryStatusBadge';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';

const TABS = [
  { key: 'to-admin', fetch: getEmpInquiriesToAdmin, label: '본사 문의',  desc: '본사(HQ)로 보낸 문의 내역' },
  { key: 'to-owner', fetch: getEmpInquiriesToOwner, label: '점주 문의',  desc: '점주에게 보낸 내부 문의 내역' },
];

export default function InquiryEmpPage() {
  const navigate = useNavigate();
  const { tab: currentTab, keyword, page, loading, go, inquiries, totalPages, total } = useInquiryList(TABS);

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      {/* 헤더 */}
      <div className="flex justify-between items-start">
        <div>
          <h2 className="text-xl font-bold text-slate-800">1:1 문의</h2>
          <p className="text-sm text-slate-500 mt-0.5">본사 또는 점주에게 문의를 남길 수 있습니다.</p>
        </div>
        <button
          onClick={() => navigate('/emp/inquiries/new')}
          className="px-5 py-2.5 bg-indigo-600 text-white text-sm font-bold rounded-xl hover:bg-indigo-700 shadow-sm transition-all active:scale-[0.98]"
        >
          + 문의 작성하기
        </button>
      </div>

      {/* 탭 */}
      <div className="flex gap-1 border-b border-slate-200">
        {TABS.map((tab) => (
          <button
            key={tab.key}
            onClick={() => go({ tab: tab.key })}
            className={`px-5 py-2.5 text-sm font-semibold rounded-t-lg border-b-2 transition-colors ${
              currentTab.key === tab.key
                ? 'border-indigo-600 text-indigo-700 bg-indigo-50'
                : 'border-transparent text-slate-500 hover:text-slate-700 hover:bg-slate-50'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {/* 탭 설명 */}
      <p className="text-xs text-slate-400">{currentTab.desc}</p>

      <ListSearch value={{ q: keyword }} onChange={go} placeholder="문의 번호, 제목" total={loading ? null : total} />

      {/* 목록 */}
      {loading ? (
        <div className="flex justify-center py-20"><Spinner size="lg" /></div>
      ) : (
        <>
          <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
            <table className="min-w-full divide-y divide-slate-200">
              <thead className="bg-slate-50">
                <tr>
                  {['번호', '상태', '제목', '등록일'].map(h => (
                    <th key={h} className="px-5 py-3 text-left text-[11px] font-semibold text-slate-500">{h}</th>
                  ))}
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 bg-white">
                {inquiries.length === 0 && (
                  <tr><td colSpan="4" className="py-10"><EmptyState message={keyword ? `'${keyword}'(으)로 찾은 문의가 없습니다.` : '등록된 문의 내역이 없습니다.'} /></td></tr>
                )}
                {inquiries.map((item, index) => {
                  const rowKey = item.inquiryId || item.id || index;
                  return (
                    <tr
                      key={rowKey}
                      onClick={() => navigate(`/emp/inquiries/${rowKey}`)}
                      className="hover:bg-slate-50 cursor-pointer transition-colors"
                    >
                      <td className="px-5 py-4 text-sm text-slate-400">{rowKey}</td>
                      <td className="px-5 py-4"><InquiryStatusBadge answered={item.answered} /></td>
                      <td className="px-5 py-4 text-sm font-semibold text-slate-800">{item.title}</td>
                      <td className="px-5 py-4 text-sm text-slate-500">{new Date(item.createdAt).toLocaleDateString('ko-KR')}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
      <Pagination page={page} totalPages={totalPages} onPageChange={(p) => go({ page: p })} />
        </>
      )}
    </div>
  );
}
