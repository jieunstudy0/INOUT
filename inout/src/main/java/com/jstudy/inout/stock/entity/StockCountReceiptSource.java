package com.jstudy.inout.stock.entity;

/**
 * 실사표에 붙은 영수증 사진이 어떻게 들어왔는지.
 * AI_SCAN: 제출 전 [영수증 인식]으로 올려 AI가 숫자를 채운 경우.
 * ATTACHED: 직원이 숫자를 직접 입력해 제출한 뒤 [영수증 첨부]로 올린 경우. AI는 제출한 숫자와 대조만 한다.
 */
public enum StockCountReceiptSource {
    AI_SCAN,
    ATTACHED
}
