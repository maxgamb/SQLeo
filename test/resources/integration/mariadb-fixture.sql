-- Run only against the disposable server created by test/integration/run-mariadb.py.
CREATE DATABASE sqleo_it_alpha;
CREATE DATABASE sqleo_it_beta;
CREATE TABLE sqleo_it_alpha.rates (
  id INT PRIMARY KEY,
  alpha_value VARCHAR(30),
  amount DECIMAL(10,2)
);
CREATE TABLE sqleo_it_beta.rates (
  id INT PRIMARY KEY,
  alpha_id INT,
  beta_value VARCHAR(30),
  amount DECIMAL(10,2),
  CONSTRAINT rates_alpha_fk FOREIGN KEY(alpha_id) REFERENCES sqleo_it_alpha.rates(id)
);
CREATE TABLE sqleo_it_alpha.children (
  id INT PRIMARY KEY,
  rate_id INT,
  CONSTRAINT child_rate_fk FOREIGN KEY(rate_id) REFERENCES sqleo_it_alpha.rates(id)
);
INSERT INTO sqleo_it_alpha.rates VALUES (1,'alpha',12.34);
INSERT INTO sqleo_it_beta.rates VALUES (2,1,'beta',56.78);
INSERT INTO sqleo_it_alpha.children VALUES (3,1);
