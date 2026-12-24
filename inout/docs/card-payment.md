# 카드 결제에서 돈이 어긋나지 않게 하기

점주는 토스페이먼츠로 예치금을 충전하고, 본사 승인을 받아 원래 카드로 돌려받을 수 있습니다.
결제사와 우리 DB는 한 트랜잭션으로 묶을 수 없어서, 중간에 끊겨도 다시 맞출 수 있게 단계를 나눴습니다.

```text
충전  주문번호·금액 저장 → 결제창 → 금액 대조 → [결제사 승인] → 예치금 증가
                                                                └─ 실패하면 카드 결제 취소
취소  점주 요청 → 본사 승인 → 예치금 먼저 차감 → [카드 부분 취소] → 완료
                                                                └─ 거절이 확인되면 예치금 복구

[ ] 안은 DB 트랜잭션 밖에서 실행합니다. 결제사 응답을 기다리는 동안 락과 DB 연결을 잡지 않습니다.
```

| 위험 | 막는 방법 |
|------|-----------|
| 결제창 주소의 금액을 바꿔 보냄 | 미리 저장한 금액과 다르면 결제사에 승인을 요청하지 않음 |
| 새로고침·동시 요청으로 두 번 충전 | 주문을 잠그고 상태를 확인, 결제사에는 멱등성 키를 보냄 |
| 결제사 응답을 받지 못함 | 실패로 단정하지 않고 '승인 중'·'취소 중'으로 두고, 다시 시도할 때 결제사 기록을 먼저 조회 |
| 응답을 받지 못한 채 점주가 창을 닫음 | 10분마다 '승인 중'에 멈춘 충전을 결제사 기록으로 마무리. 승인을 새로 보내지 않고 조회만 하며, 금액이 다르면 처리하지 않고 오류 로그를 남김 |
| 토스의 409(처리 중)를 거절로 오해해 카드와 예치금으로 두 번 환불 | 거절 응답이어도 결제사에 남은 금액을 확인한 뒤에만 예치금을 되돌림 |
| 운영에서 키가 빠져 공짜로 충전 | 가짜 결제는 개발·테스트에서만 쓰고, 운영에서 키가 없으면 카드 충전을 막음 |

**코드**: [`CardChargeService`](../src/main/java/com/jstudy/inout/payment/service/CardChargeService.java) · [`CardChargeReconcileScheduler`](../src/main/java/com/jstudy/inout/payment/service/CardChargeReconcileScheduler.java) · [`CardCancelService`](../src/main/java/com/jstudy/inout/payment/service/CardCancelService.java) · [`CardChargeServiceTest`](../src/test/java/com/jstudy/inout/payment/service/CardChargeServiceTest.java) · [`CardCancelServiceTest`](../src/test/java/com/jstudy/inout/payment/service/CardCancelServiceTest.java)

