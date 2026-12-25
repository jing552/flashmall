UPDATE site_contents
SET link_url = '/campaign/year-end',
    link_text = '查看活动',
    content = '年终好物节开启，全场好物搭配满减券与无门槛券，领券下单更划算。活动期间优惠券数量有限，先到先得。'
WHERE type = 'ANNOUNCEMENT'
  AND title LIKE '%年终好物节%';

INSERT INTO coupons (name, threshold_amount, discount_amount, total_quantity, claimed_count,
                     claim_start, claim_end, valid_start, valid_end, description, status,
                     created_at, updated_at)
SELECT '满 100 减 15', 100.00, 15.00, 200, 0,
       DATE_SUB(NOW(3), INTERVAL 1 DAY), DATE_ADD(NOW(3), INTERVAL 60 DAY),
       DATE_SUB(NOW(3), INTERVAL 1 DAY), DATE_ADD(NOW(3), INTERVAL 60 DAY),
       '全场通用，单笔订单满 100 元可用，一单限用一张', 'ENABLED', NOW(3), NOW(3)
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM coupons WHERE name = '满 100 减 15');

INSERT INTO coupons (name, threshold_amount, discount_amount, total_quantity, claimed_count,
                     claim_start, claim_end, valid_start, valid_end, description, status,
                     created_at, updated_at)
SELECT '满 200 减 30', 200.00, 30.00, 100, 0,
       DATE_SUB(NOW(3), INTERVAL 1 DAY), DATE_ADD(NOW(3), INTERVAL 60 DAY),
       DATE_SUB(NOW(3), INTERVAL 1 DAY), DATE_ADD(NOW(3), INTERVAL 60 DAY),
       '全场通用，单笔订单满 200 元可用，一单限用一张', 'ENABLED', NOW(3), NOW(3)
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM coupons WHERE name = '满 200 减 30');

INSERT INTO coupons (name, threshold_amount, discount_amount, total_quantity, claimed_count,
                     claim_start, claim_end, valid_start, valid_end, description, status,
                     created_at, updated_at)
SELECT '无门槛 5 元券', 0.00, 5.00, 300, 0,
       DATE_SUB(NOW(3), INTERVAL 1 DAY), DATE_ADD(NOW(3), INTERVAL 60 DAY),
       DATE_SUB(NOW(3), INTERVAL 1 DAY), DATE_ADD(NOW(3), INTERVAL 60 DAY),
       '全场通用，无使用门槛，一单限用一张', 'ENABLED', NOW(3), NOW(3)
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM coupons WHERE name = '无门槛 5 元券');
