package com.jstudy.inout.request.entity;

/** 덜 왔거나 파손된 물건이 매장 기록(받은 수량·매장 재고)에 들어 있는지. 본사가 신고를 확인할 때 고른다 */
public enum IssueStoreStock {
    /** 수령 확인 때 이미 빼고 적었다 → 매장 기록은 그대로 */
    NOT_COUNTED("수령 때 이미 빼고 적음"),
    /** 받은 수량에 넣어 매장 재고에 들어 있다 → 매장 재고와 받은 수량에서 뺀다 */
    IN_STOCK("매장 재고에서 뺌"),
    /** 받은 수량에 넣었지만 점주가 재고 조정으로 이미 뺐다 → 받은 수량에서만 뺀다 */
    ADJUSTED("점주가 이미 재고에서 뺌");

    private final String label;

    IssueStoreStock(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
