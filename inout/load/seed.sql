-- 부하 테스트용 큰 데이터: 최근 1년 발주 20,000건(품목 60,000줄)과 결제 내역 20,000건. 시험 전용 DB에만 넣는다.
SET SESSION cte_max_recursion_depth = 30000;
SET @base = (SELECT MAX(order_id) FROM order_request);
SET @items = (SELECT COUNT(*) FROM item);
CREATE TEMPORARY TABLE n AS WITH RECURSIVE s(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM s WHERE i < 20000) SELECT i FROM s;
CREATE TEMPORARY TABLE emp AS SELECT user_id, store_id, ROW_NUMBER() OVER (ORDER BY user_id) - 1 AS rn FROM user WHERE email LIKE 'emp%@test.com';
SET @emps = (SELECT COUNT(*) FROM emp);
INSERT INTO order_request (order_id, order_type, status, total_price, request_user_id, process_user_id, request_date, process_date)
  SELECT @base + n.i, 'STORE_ORDER', 'APPROVED', 30000, e.user_id, 1, NOW() - INTERVAL (n.i * 26) MINUTE, NOW() - INTERVAL (n.i * 26) MINUTE
  FROM n JOIN emp e ON e.rn = n.i % @emps;
INSERT INTO order_detail (order_id, item_id, request_quantity, item_price_snapshot, status, is_ai_suggested, created_at)
  SELECT @base + n.i, (n.i * 7 + k.k * 13) % @items + 1, 1, 10000, 'APPROVED', 0, NOW() - INTERVAL (n.i * 26) MINUTE
  FROM n JOIN (SELECT 0 k UNION ALL SELECT 1 UNION ALL SELECT 2) k;
INSERT INTO deposit_history (deposit_account_id, type, amount, balance_after, description, processed_by, requested_by, source_type, source_id, created_at)
  SELECT a.id, 'PAYMENT', 30000, a.balance, CONCAT('발주 결제 (#', @base + n.i, ')'), 1, e.user_id, 'ORDER_PAYMENT', @base + n.i, NOW() - INTERVAL (n.i * 26) MINUTE
  FROM n JOIN emp e ON e.rn = n.i % @emps JOIN deposit_account a ON a.store_id = e.store_id;
ANALYZE TABLE order_request, order_detail, deposit_history;
SELECT COUNT(*) AS orders FROM order_request;
