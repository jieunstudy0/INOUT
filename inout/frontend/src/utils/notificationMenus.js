/**
 * 알림 목록의 탭. key는 서버 NotificationMenu, 이름과 순서는 각 역할의 위쪽 메뉴(navMenus.js)를 따른다.
 * 알림이 오지 않는 메뉴는 넣지 않는다.
 */
const MENUS = {
  emp: [['STOCK', '매장 재고'], ['ORDER', '발주'], ['REQUEST', '수정 요청'], ['DEPOSIT', '예치금'], ['PEOPLE', '내 근무']],
  owner: [['STOCK', '매장 재고'], ['ORDER', '발주 · 배송'], ['PEOPLE', '직원'], ['REQUEST', '수정 요청'], ['DEPOSIT', '예치금']],
  admin: [['ORDER', '발주 · 배송'], ['REQUEST', '수정 요청'], ['PEOPLE', '인사'], ['DEPOSIT', '예치금']],
};

/** 지금 주소(/emp, /owner, /admin)에 맞는 탭 [{ key, label }] */
export function notificationMenus(pathname) {
  return (MENUS[pathname.split('/')[1]] || MENUS.emp).map(([key, label]) => ({ key, label }));
}
