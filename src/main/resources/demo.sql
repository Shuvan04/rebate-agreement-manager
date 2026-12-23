-- Fills an empty database once: a software firm, its reseller partners and what it sells through them.
-- cost_price is what one licence, subscription or device costs the firm (hosting, support, vendor fees).
-- Two partners get the same levels but different rebate types, to compare them.
INSERT INTO customers (id, name) VALUES (1, 'Asha Infotech'), (2, 'Ravi Computers'), (3, 'Metro Systems');
INSERT INTO products (id, name, cost_price) VALUES
  (1, 'Endpoint Security Licence', 320), (2, 'Cloud Backup Subscription', 1050), (3, 'CRM Pro Licence', 1300),
  (4, 'Data Analytics Suite', 5200), (5, 'Wi-Fi Router', 1750), (6, 'Mechanical Keyboard', 1150);
INSERT INTO agreements (id, name, customer_id, start_date, end_date, rule_name) VALUES
  (1, 'Asha Infotech 2026 software rebate', 1, '2026-01-01', '2026-12-31', 'top-rate'),
  (2, 'Metro Systems 2026 software rebate', 3, '2026-01-01', '2026-12-31', 'each-band');
INSERT INTO agreement_products (agreement_id, product_id) VALUES (1, 1), (1, 2), (1, 3), (2, 1), (2, 2), (2, 3);
INSERT INTO rebate_levels (agreement_id, from_amount, percent) VALUES
  (1, 0, 0), (1, 500000, 2), (1, 1000000, 3), (2, 0, 0), (2, 500000, 2), (2, 1000000, 3);
INSERT INTO agreement_history (agreement_id, status) VALUES (1, 'DRAFT'), (2, 'DRAFT');
