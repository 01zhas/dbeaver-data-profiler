-- Synthetic data for the integration tests.
CREATE TABLE dp_sales (id int PRIMARY KEY, city text, amount numeric(12,2), day_ date);
-- 1000 rows: 4 cities in turn, every 10th city NULL; amount = id, NULL for every 50th row; days spread over 2026.
INSERT INTO dp_sales
SELECT i,
       CASE WHEN i % 10 = 0 THEN NULL ELSE (ARRAY['Almaty','Astana','Shymkent','Aktau'])[1 + i % 4] END,
       CASE WHEN i % 50 = 0 THEN NULL ELSE i END,
       date '2026-01-01' + (i % 365)
FROM generate_series(1, 1000) i;
-- Every fetched row costs 10 ms: the first 200 rows take 2 s, the whole view about 60 s.
CREATE VIEW dp_slow AS SELECT i AS id, pg_sleep(0.01)::text AS nap FROM generate_series(1, 6000) i;
