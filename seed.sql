-- DataGrip での目視確認用シードデータ（PLAN.md §6）。
--
-- 何度流しても同じ状態になるよう DROP から始める。確認したいのは次の 4 点:
--   1. スキーマツリーにテーブルとビューが並び、_cf_* / sqlite_* が現れないこと
--   2. 外部キーがツリー上で関連として表示されること（自己参照・複合キーを含む）
--   3. 型アフィニティごとに列が正しく表示・編集できること
--   4. 日本語・絵文字・改行を含む文字列が化けずに往復すること
--
-- 投入は `./gradlew seedD1`。実行対象は統合テスト用の使い捨て DB のみを想定している。

DROP VIEW IF EXISTS seed_order_summary;
DROP TABLE IF EXISTS seed_order_items;
DROP TABLE IF EXISTS seed_orders;
DROP TABLE IF EXISTS seed_products;
DROP TABLE IF EXISTS seed_customers;
DROP TABLE IF EXISTS seed_types;

-- 顧客。自己参照の外部キー（紹介者）を持たせ、ツリー上での自己参照表示を確認する。
CREATE TABLE seed_customers (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    email TEXT UNIQUE,
    referred_by INTEGER REFERENCES seed_customers(id) ON DELETE SET NULL,
    note TEXT DEFAULT '特記事項なし',
    created_at TEXT NOT NULL DEFAULT '2026-01-01T00:00:00Z'
);

CREATE TABLE seed_products (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    code TEXT NOT NULL UNIQUE,
    name TEXT NOT NULL,
    unit_price REAL NOT NULL,
    in_stock INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE seed_orders (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    customer_id INTEGER NOT NULL REFERENCES seed_customers(id) ON DELETE CASCADE,
    ordered_on TEXT NOT NULL,
    memo TEXT
);

-- 複合主キー + 2 本の外部キー。getPrimaryKeys の KEY_SEQ と getImportedKeys の複数行を確認する。
CREATE TABLE seed_order_items (
    order_id INTEGER NOT NULL REFERENCES seed_orders(id) ON DELETE CASCADE,
    product_id INTEGER NOT NULL REFERENCES seed_products(id) ON UPDATE CASCADE,
    quantity INTEGER NOT NULL DEFAULT 1,
    PRIMARY KEY (order_id, product_id)
);

-- SQLite の型アフィニティを一通り並べ、列の型表示と編集を確認する。
CREATE TABLE seed_types (
    id INTEGER PRIMARY KEY,
    as_integer INTEGER,
    as_bigint BIGINT,
    as_text TEXT,
    as_varchar VARCHAR(20),
    as_real REAL,
    as_double DOUBLE,
    as_numeric NUMERIC,
    as_decimal DECIMAL(10, 2),
    as_boolean BOOLEAN,
    as_date DATE,
    as_datetime DATETIME,
    as_blob BLOB,
    untyped
);

CREATE VIEW seed_order_summary AS
SELECT
    o.id AS order_id,
    c.name AS customer_name,
    o.ordered_on,
    SUM(i.quantity * p.unit_price) AS total_price
FROM seed_orders o
JOIN seed_customers c ON c.id = o.customer_id
JOIN seed_order_items i ON i.order_id = o.id
JOIN seed_products p ON p.id = i.product_id
GROUP BY o.id, c.name, o.ordered_on;

INSERT INTO seed_customers (id, name, email, referred_by, note) VALUES
    (1, '山田 太郎', 'taro@example.com', NULL, '初回登録の顧客'),
    (2, '鈴木 花子', 'hanako@example.com', 1, '山田さんからの紹介'),
    (3, 'Ólafur Ægir', 'olafur@example.com', 1, 'アクセント付きラテン文字の確認'),
    (4, '田中 一郎', NULL, 2, NULL);

INSERT INTO seed_products (id, code, name, unit_price, in_stock) VALUES
    (1, 'PEN-001', '万年筆（極細）', 3800.0, 1),
    (2, 'NTB-002', 'ノート A5 方眼', 480.5, 1),
    (3, 'INK-003', 'インク 30ml 🖋', 1200.0, 0),
    (4, 'CLP-004', 'クリップ 100 個入り', 320.0, 1);

INSERT INTO seed_orders (id, customer_id, ordered_on, memo) VALUES
    (1, 1, '2026-07-01', '贈答用に包装'),
    (2, 2, '2026-07-15', NULL),
    (3, 1, '2026-08-02', '改行を含むメモ:
2 行目です'),
    (4, 4, '2026-08-10', 'アポストロフィ '' を含むメモ');

INSERT INTO seed_order_items (order_id, product_id, quantity) VALUES
    (1, 1, 1),
    (1, 2, 3),
    (2, 2, 10),
    (2, 4, 2),
    (3, 1, 2),
    (3, 3, 1),
    (4, 4, 5);

INSERT INTO seed_types
    (id, as_integer, as_bigint, as_text, as_varchar, as_real, as_double, as_numeric,
     as_decimal, as_boolean, as_date, as_datetime, as_blob, untyped)
VALUES
    (1, 42, 9007199254740993, '通常の文字列', 'varchar', 1.5, 2.25, 100, 1234.56, 1,
     '2026-08-12', '2026-08-12T09:30:00Z', NULL, 'アフィニティ無し'),
    (2, -1, -9007199254740993, '絵文字 🎌 と改行
入り', 'ｱｲｳｴｵ', -0.5, 3.141592653589793, 0, -0.01, 0,
     '1999-12-31', '1999-12-31T23:59:59Z', NULL, 12345),
    (3, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL);
