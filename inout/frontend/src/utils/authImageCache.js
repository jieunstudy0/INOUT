import { renewAccessToken } from './session';

/**
 * 로그인해야 볼 수 있는 업로드 사진(/uploads/...)을 토큰을 붙여 받아, 브라우저 안의 임시 주소(blob:)로 기억해 둔다.
 * 사진 주소는 바뀌지 않으므로 한 번 받은 사진은 화면을 옮겨도 다시 받지 않는다.
 *
 * 임시 주소는 URL.revokeObjectURL로 풀어 주기 전까지 사진 데이터를 메모리에 붙잡아 둔다.
 * 예전에는 한 번 만든 주소를 풀지 않아, 사진이 많은 목록을 오래 넘기면 메모리가 계속 늘었다.
 * 지금은 사진마다 "보여 주고 있는 화면 수(refs)"를 세고, 기억한 사진이 MAX_CACHED를 넘으면
 * 아무 화면도 쓰지 않는 사진부터(오래 안 쓴 순서로) 풀어 준다. 보여 주는 중인 사진은 풀지 않는다.
 * (화면이 사라질 때마다 바로 풀면, 다른 화면에서 같은 사진을 다시 받아야 해서 기억해 두는 의미가 없어진다)
 */
export const MAX_CACHED = 120;

const cache = new Map(); // url -> { promise: Promise<blobUrl | null>, refs: number, blobUrl: string | null }

/** 로그인 시간이 지나 막히면(401) 이어 받아 한 번 다시 받는다 */
async function fetchWithLogin(url) {
  const get = (token) => fetch(url, { headers: token ? { Authorization: `Bearer ${token}` } : {} });
  const token = localStorage.getItem('accessToken');
  const res = await get(token);
  if (res.status !== 401) return res;
  const renewed = await renewAccessToken(token);
  return renewed ? get(renewed) : res;
}

/** 사진을 쓰기 시작한다. 돌려준 release()를 화면이 사라질 때 불러야 한다. */
export function acquireAuthImage(url) {
  let entry = cache.get(url);
  if (!entry) {
    entry = { refs: 0, blobUrl: null, promise: null };
    const created = entry;
    created.promise = fetchWithLogin(url)
      .then((res) => (res.ok ? res.blob() : null))
      .then((blob) => (blob ? URL.createObjectURL(blob) : null))
      .catch(() => null)
      .then((result) => {
        if (!result) {
          if (cache.get(url) === created) cache.delete(url); // 실패하면 다음에 다시 시도한다
        } else {
          created.blobUrl = result;
        }
        return result;
      });
    cache.set(url, entry);
  } else {
    // Map은 넣은 순서를 기억한다 → 다시 쓴 사진을 맨 뒤로 옮겨 "최근에 쓴 것"으로 만든다
    cache.delete(url);
    cache.set(url, entry);
  }
  entry.refs += 1;
  const held = entry;
  let released = false;
  return {
    promise: held.promise,
    release() {
      if (released) return;
      released = true;
      held.refs -= 1;
      prune();
    },
  };
}

/** 아무 화면도 쓰지 않는 사진을 오래된 것부터 풀어 기억한 수를 MAX_CACHED 이하로 줄인다. */
function prune() {
  if (cache.size <= MAX_CACHED) return;
  for (const [url, entry] of cache) {
    if (cache.size <= MAX_CACHED) break;
    if (entry.refs > 0 || !entry.blobUrl) continue; // 보여 주는 중이거나 아직 받는 중이면 둔다
    URL.revokeObjectURL(entry.blobUrl);
    cache.delete(url);
  }
}

/** 기억한 사진을 모두 풀어 준다 (확인·로그아웃용). 보여 주는 중인 사진도 푼다. */
export function clearAuthImageCache() {
  for (const entry of cache.values()) {
    if (entry.blobUrl) URL.revokeObjectURL(entry.blobUrl);
  }
  cache.clear();
}

/** 지금 기억하고 있는 사진 수와, 화면에서 쓰는 중인 사진 수 (확인용) */
export function authImageCacheStats() {
  let inUse = 0;
  for (const entry of cache.values()) if (entry.refs > 0) inUse += 1;
  return { cached: cache.size, inUse };
}
