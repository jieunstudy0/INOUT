#!/usr/bin/env bash
# 부하 테스트 실행. 사용법: load/run.sh <env 파일> [browse|order|approve ...]   (준비 방법은 load/README.md)
set -euo pipefail
export MSYS_NO_PATHCONV=1
ENV_FILE=${1:?env 파일 경로를 적어 주세요}; shift
STEPS=${*:-browse order approve}
HERE=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))
dc() { docker compose --env-file "$ENV_FILE" -f "$HERE/docker-compose.yml" "$@"; }
sql() { dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root -N --default-character-set=utf8mb4 inout' <<<"$1" | tr -d '\r'; }
k6() { local f=$1; shift; docker run --rm --network inout-load_default --cpuset-cpus 2-7 -v "$HERE:/load:ro" -e DEMO_PASSWORD "$@" grafana/k6:1.4.2 run --quiet "/load/$f"; }
same() { if [ "$2" = "$3" ]; then echo "  맞음  $1: $2"; else echo "  틀림  $1: $2 (예상 $3)"; FAIL=1; fi; }
export DEMO_PASSWORD=$(sed -n 's/^DEMO_PASSWORD=//p' "$ENV_FILE" | tr -d '\r')
FAIL=0
ITEM=1; STORE_USER="(SELECT user_id FROM user WHERE email='owner1@test.com')"
ACC="(SELECT a.id FROM deposit_account a JOIN user u ON u.store_id=a.store_id WHERE u.email='owner1@test.com')"

for step in $STEPS; do
  echo "== $step"
  case $step in
    browse) k6 browse.js -e LEVELS || FAIL=1 ;;
    order)
      sql "UPDATE item SET unit_price=10000, current_stock=100000 WHERE item_id=$ITEM; UPDATE deposit_account a JOIN user u ON u.store_id=a.store_id SET a.balance=1000000 WHERE u.email='owner1@test.com';"
      H0=$(sql "SELECT COALESCE(MAX(id),0) FROM deposit_history"); O0=$(sql "SELECT COALESCE(MAX(order_id),0) FROM order_request")
      k6 order.js -e ITEM_ID=$ITEM || FAIL=1
      same "만들어진 발주" "$(sql "SELECT COUNT(*) FROM order_request WHERE order_id>$O0")" 100
      same "예치금 잔액" "$(sql "SELECT balance FROM deposit_account WHERE id=$ACC")" 0
      same "결제 내역 합계" "$(sql "SELECT SUM(amount) FROM deposit_history WHERE id>$H0 AND type='PAYMENT'")" 1000000
      same "잔액이 겹친 내역" "$(sql "SELECT COUNT(*)-COUNT(DISTINCT balance_after) FROM deposit_history WHERE id>$H0")" 0 ;;
    approve)
      ORDERS=$(sql "SELECT CONCAT(o.order_id,':',d.order_detail_id) FROM order_request o JOIN order_detail d ON d.order_id=o.order_id WHERE o.status='ORDERED' AND o.total_price=10000 AND d.item_id=$ITEM AND o.request_user_id=$STORE_USER ORDER BY o.order_id DESC LIMIT 100" | paste -sd, -)
      [ "$(tr ',' '\n' <<<"$ORDERS" | grep -c :)" = 100 ] || { echo "order 단계를 먼저 실행해 주세요"; exit 1; }
      IDS=$(sed -E 's/:[0-9]+//g' <<<"$ORDERS")
      sql "UPDATE item SET current_stock=50 WHERE item_id=$ITEM"
      B0=$(sql "SELECT balance FROM deposit_account WHERE id=$ACC"); U0=$(sql "SELECT COALESCE(MAX(history_id),0) FROM stock_usage_history")
      k6 approve.js -e ORDERS="$ORDERS" || FAIL=1
      same "승인된 발주" "$(sql "SELECT COUNT(*) FROM order_request WHERE order_id IN ($IDS) AND status='APPROVED'")" 50
      same "자동 반려된 발주" "$(sql "SELECT COUNT(*) FROM order_request WHERE order_id IN ($IDS) AND status='REJECTED'")" 50
      same "남은 재고" "$(sql "SELECT current_stock FROM item WHERE item_id=$ITEM")" 0
      same "재고 차감 기록" "$(sql "SELECT COUNT(*) FROM stock_usage_history WHERE history_id>$U0 AND item_id=$ITEM")" 50
      same "만들어진 배송" "$(sql "SELECT COUNT(*) FROM delivery WHERE order_id IN ($IDS)")" 50
      same "환불된 예치금" "$(( $(sql "SELECT balance FROM deposit_account WHERE id=$ACC") - B0 ))" 500000 ;;
  esac
done
[ $FAIL = 0 ] && echo "모두 통과" || { echo "실패한 항목이 있습니다"; exit 1; }
