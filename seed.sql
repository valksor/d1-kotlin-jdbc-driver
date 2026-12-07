-- Seed data for visual checks in DataGrip (PLAN.md §6).
--
-- Starts with DROP so that repeated runs give the same state. Four things to check:
--   1. Tables and views are listed in the schema tree, and _cf_* / sqlite_* do not appear
--   2. Foreign keys are shown as relations in the tree (including self-referencing and composite keys)
--   3. Columns of each type affinity display and edit correctly
--   4. Strings with non-ASCII characters, emoji, and newlines round-trip without corruption
--
-- Load with `./gradlew seedD1`. Intended only for the disposable integration test DB.

DROP VIEW IF EXISTS seed_order_summary;
DROP TABLE IF EXISTS seed_order_items;
DROP TABLE IF EXISTS seed_orders;
DROP TABLE IF EXISTS seed_products;
DROP TABLE IF EXISTS seed_customers;
DROP TABLE IF EXISTS seed_types;

-- Customers. A self-referencing foreign key (referrer) checks how self-references show in the tree.
CREATE TABLE seed_customers (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    email TEXT UNIQUE,
    referred_by INTEGER REFERENCES seed_customers(id) ON DELETE SET NULL,
    note TEXT DEFAULT 'No special notes',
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

-- Composite primary key + 2 foreign keys. Checks KEY_SEQ in getPrimaryKeys and multiple rows in getImportedKeys.
CREATE TABLE seed_order_items (
    order_id INTEGER NOT NULL REFERENCES seed_orders(id) ON DELETE CASCADE,
    product_id INTEGER NOT NULL REFERENCES seed_products(id) ON UPDATE CASCADE,
    quantity INTEGER NOT NULL DEFAULT 1,
    PRIMARY KEY (order_id, product_id)
);

-- Covers the SQLite type affinities to check column type display and editing.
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
    (1, 'Taro Yamada', 'taro@example.com', NULL, 'First registered customer'),
    (2, 'Hanako Suzuki', 'hanako@example.com', 1, 'Referred by Yamada'),
    (3, 'Ólafur Ægir', 'olafur@example.com', 1, 'Check for accented Latin letters'),
    (4, 'Ichiro Tanaka', NULL, 2, NULL);

INSERT INTO seed_products (id, code, name, unit_price, in_stock) VALUES
    (1, 'PEN-001', 'Fountain pen (extra fine)', 3800.0, 1),
    (2, 'NTB-002', 'Notebook A5 grid', 480.5, 1),
    (3, 'INK-003', 'Ink 30ml 🖋', 1200.0, 0),
    (4, 'CLP-004', 'Paper clips, pack of 100', 320.0, 1);

INSERT INTO seed_orders (id, customer_id, ordered_on, memo) VALUES
    (1, 1, '2026-07-01', 'Gift wrap'),
    (2, 2, '2026-07-15', NULL),
    (3, 1, '2026-08-02', 'Memo with a newline:
This is line 2'),
    (4, 4, '2026-08-10', 'Memo with an apostrophe '' inside');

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
    (1, 42, 9007199254740993, 'Plain string', 'varchar', 1.5, 2.25, 100, 1234.56, 1,
     '2026-08-12', '2026-08-12T09:30:00Z', NULL, 'No affinity'),
    (2, -1, -9007199254740993, 'Emoji 🎌 and a
newline', 'àéîõü', -0.5, 3.141592653589793, 0, -0.01, 0,
     '1999-12-31', '1999-12-31T23:59:59Z', NULL, 12345),
    (3, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL);
