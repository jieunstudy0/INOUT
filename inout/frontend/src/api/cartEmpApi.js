import client, { unwrap } from './apiClient';

/** 장바구니: { items: [{ cartId, itemId, itemName, quantity, unitPrice, subTotal }], totalQuantity, totalPrice } */
export function getCart() {
  return unwrap(client.get('/emp/carts', { errorContext: '장바구니를 불러오지 못했습니다.' }));
}

/** options.silent: 실패해도 공통 오류 알림을 띄우지 않는다 (여러 개를 담고 결과를 한 번에 알릴 때) */
export function addToCart(itemId, quantity, options = {}) {
  return unwrap(client.post('/emp/carts', { itemId, quantity }, { silent: options.silent }));
}