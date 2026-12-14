import { useEffect, useState } from 'react';
import { acquireAuthImage } from '../../utils/authImageCache';

/**
 * 로그인해야 볼 수 있는 업로드 사진(/uploads/...)을 보여 준다.
 *
 * <img src="/uploads/..">는 로그인 토큰(Authorization 헤더)을 보내지 못해 401이 난다.
 * 그래서 토큰을 붙여 fetch로 받아 브라우저 안의 임시 주소(blob:)로 바꿔 보여 준다.
 * 받은 사진은 utils/authImageCache가 기억하고, 화면이 사라지면 release()로 "이제 안 쓴다"고 알린다.
 * 아무 화면도 쓰지 않는 사진은 기억한 수가 많아지면 임시 주소를 풀어 메모리를 돌려준다.
 */
export default function AuthImage({ src, fallback, alt = '', ...rest }) {
  const needsAuth = !!src && src.startsWith('/uploads/');
  const [resolved, setResolved] = useState({ src: null, from: null });

  useEffect(() => {
    if (!needsAuth) return undefined;
    let alive = true;
    const handle = acquireAuthImage(src);
    handle.promise.then((blobUrl) => { if (alive) setResolved({ src: blobUrl, from: src }); });
    return () => {
      alive = false;
      handle.release();
    };
  }, [src, needsAuth]);

  let shown;
  if (!src) shown = fallback;
  else if (!needsAuth) shown = src;
  else if (resolved.from === src) shown = resolved.src || fallback;
  else shown = null; // 받는 중

  if (!shown) return <span aria-hidden className={`block bg-slate-100 ${rest.className || ''}`} style={rest.style} />;
  return <img src={shown} alt={alt} {...rest} />;
}
