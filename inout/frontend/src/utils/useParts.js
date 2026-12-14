import { useCallback, useEffect, useRef, useState } from 'react';

/**
 * 화면 하나가 여러 목록을 따로 불러올 때 쓴다. 하나가 실패해도 나머지는 보인다.
 * loaders: { 이름: () => Promise } — 다시 그릴 때마다 새로 만들지 않도록 컴포넌트 밖에 둔다.
 * 돌려주는 값 parts[이름]: undefined = 불러오는 중, null = 불러오지 못함, 그 밖 = 받은 값.
 * reload를 부르면 새 값이 올 때까지 앞의 값을 그대로 둔다.
 */
export function useParts(loaders) {
  const [parts, setParts] = useState({});
  const latest = useRef(0);

  const reload = useCallback(() => {
    const seq = ++latest.current;
    const put = (name, value) => { if (seq === latest.current) setParts((p) => ({ ...p, [name]: value })); };
    return Promise.all(Object.entries(loaders).map(([name, load]) =>
      load().then((v) => put(name, v ?? null), () => put(name, null))));
  }, [loaders]);

  useEffect(() => {
    reload();
    return () => { latest.current += 1; };   // 화면을 떠난 뒤 온 답은 버린다
  }, [reload]);

  return { parts, reload };
}
