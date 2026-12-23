-- Runs every time the app starts, so it must be safe to run again on an existing database.
CREATE TABLE IF NOT EXISTS customers (
  id   INT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(100) NOT NULL UNIQUE
);

CREATE TABLE IF NOT EXISTS products (
  id         INT AUTO_INCREMENT PRIMARY KEY,
  name       VARCHAR(100)  NOT NULL UNIQUE,
  cost_price DECIMAL(12,2) NOT NULL CHECK (cost_price >= 0)
);

-- rule_name is the name of a script in the rules folder, without .groovy.
CREATE TABLE IF NOT EXISTS agreements (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  name        VARCHAR(100) NOT NULL,
  customer_id INT          NOT NULL,
  start_date  DATE         NOT NULL,
  end_date    DATE         NOT NULL,
  rule_name   VARCHAR(50)  NOT NULL,
  status      VARCHAR(10)  NOT NULL DEFAULT 'DRAFT',
  CHECK (end_date >= start_date),
  FOREIGN KEY (customer_id) REFERENCES customers (id)
);

CREATE TABLE IF NOT EXISTS agreement_products (
  agreement_id BIGINT NOT NULL,
  product_id   INT    NOT NULL,
  PRIMARY KEY (agreement_id, product_id),
  FOREIGN KEY (agreement_id) REFERENCES agreements (id),
  FOREIGN KEY (product_id) REFERENCES products (id)
);

CREATE TABLE IF NOT EXISTS rebate_levels (
  agreement_id BIGINT        NOT NULL,
  from_amount  DECIMAL(16,2) NOT NULL CHECK (from_amount >= 0),
  percent      DECIMAL(5,2)  NOT NULL CHECK (percent BETWEEN 0 AND 100),
  PRIMARY KEY (agreement_id, from_amount),
  FOREIGN KEY (agreement_id) REFERENCES agreements (id)
);

CREATE TABLE IF NOT EXISTS agreement_history (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  agreement_id BIGINT       NOT NULL,
  status       VARCHAR(10)  NOT NULL,
  note         VARCHAR(500),
  changed_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (agreement_id) REFERENCES agreements (id)
);

-- One random value that signs login cookies. Deleting it logs everyone out at the next start.
CREATE TABLE IF NOT EXISTS login_key (
  id     TINYINT  PRIMARY KEY,
  secret CHAR(64) NOT NULL
);

-- sale_ref is unique so importing the same file twice adds nothing.
CREATE TABLE IF NOT EXISTS sales (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  sale_ref    VARCHAR(50)   NOT NULL UNIQUE,
  sold_on     DATE          NOT NULL,
  product_id  INT           NOT NULL,
  customer_id INT           NOT NULL,
  quantity    INT           NOT NULL CHECK (quantity > 0),
  unit_price  DECIMAL(12,2) NOT NULL CHECK (unit_price >= 0),
  unit_cost   DECIMAL(12,2) NOT NULL,
  FOREIGN KEY (product_id) REFERENCES products (id),
  FOREIGN KEY (customer_id) REFERENCES customers (id)
);
