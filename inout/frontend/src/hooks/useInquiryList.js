import { useCallback, useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';

const PAGE_SIZE = 10;
const NONE = { content: [], totalPages: 0, totalElements: 0 };

/**
 * 문의 목록 (본사·점주·직원 공용). 탭·검색어·쪽은 주소에 둔다: 상세를 보고 뒤로 와도 보던 목록 그대로다.
 * @param tabs [{ key, fetch(params) }] — 화면 밖에 둔 고정 배열이어야 한다
 */
export default function useInquiryList(tabs) {
  const [params, setParams] = useSearchParams();
  const tab = tabs.find((t) => t.key === params.get('tab')) || tabs[0];
  const keyword = params.get('q') || '';
  const page = Math.max(0, Math.floor(Number(params.get('page'))) || 0);
  const [data, setData] = useState(NONE);
  const [loading, setLoading] = useState(true);
  const latest = useRef(0);   // 늦게 온 예전 조건의 응답이 지금 목록을 덮지 않게 한다

  const load = useCallback(() => {
    const seq = ++latest.current;
    setLoading(true);
    tab.fetch({ page, size: PAGE_SIZE, keyword: keyword || undefined })
      .then((d) => { if (seq === latest.current) setData({ ...NONE, ...d }); })
      .catch(() => { if (seq === latest.current) setData(NONE); })
      .finally(() => { if (seq === latest.current) setLoading(false); });
  }, [tab, keyword, page]);
  useEffect(() => { load(); }, [load]);

  /** 탭이나 검색어를 바꾸면 첫 쪽으로 간다 */
  const go = (next) => {
    const value = { tab: tab.key, q: keyword, page: 0, ...next };
    if (value.tab === tabs[0].key) value.tab = '';
    setParams(Object.fromEntries(Object.entries(value).filter(([, v]) => v).map(([k, v]) => [k, String(v)])));
  };

  return { tab, keyword, page, loading, go, inquiries: data.content, totalPages: data.totalPages, total: data.totalElements };
}
