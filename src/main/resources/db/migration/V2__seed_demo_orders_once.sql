-- 只在首次迁移时生成演示订单。日期为首次初始化当天（北京时间），以后不覆盖。
SET @demo_today = DATE(CONVERT_TZ(UTC_TIMESTAMP(), '+00:00', '+08:00'));
INSERT INTO as_orders (order_id, customer_id, product_name, customized, purchase_date, received_date, status) VALUES
('O1001', 'U1001', '无线蓝牙耳机', FALSE, DATE_SUB(@demo_today, INTERVAL 5 DAY), DATE_SUB(@demo_today, INTERVAL 3 DAY), 'RECEIVED'),
('O1002', 'U1001', '机械键盘', FALSE, DATE_SUB(@demo_today, INTERVAL 12 DAY), DATE_SUB(@demo_today, INTERVAL 10 DAY), 'RECEIVED'),
('O1003', 'U1001', '空气净化器', FALSE, DATE_SUB(@demo_today, INTERVAL 105 DAY), DATE_SUB(@demo_today, INTERVAL 100 DAY), 'RECEIVED'),
('O1004', 'U1001', '扫地机器人', FALSE, DATE_SUB(@demo_today, INTERVAL 405 DAY), DATE_SUB(@demo_today, INTERVAL 400 DAY), 'RECEIVED'),
('O1005', 'U1001', '便携显示器', FALSE, DATE_SUB(@demo_today, INTERVAL 2 DAY), NULL, 'SHIPPED'),
('O1006', 'U1001', '定制刻字保温杯', TRUE, DATE_SUB(@demo_today, INTERVAL 8 DAY), DATE_SUB(@demo_today, INTERVAL 3 DAY), 'RECEIVED'),
('O2001', 'U2002', '摄影镜头', FALSE, DATE_SUB(@demo_today, INTERVAL 9 DAY), DATE_SUB(@demo_today, INTERVAL 7 DAY), 'RECEIVED');
