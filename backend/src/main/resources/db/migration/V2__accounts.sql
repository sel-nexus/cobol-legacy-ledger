CREATE SEQUENCE account_id_sequence MINVALUE 1 MAXVALUE 9999999999 NO CYCLE;
CREATE TABLE accounts (
    id varchar(10) PRIMARY KEY DEFAULT nextval('account_id_sequence')::text CHECK (id ~ '^[0-9]{1,10}$'),
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name varchar(30) NOT NULL CHECK (name = trim(name) AND length(name) BETWEEN 1 AND 30 AND name !~ '[<>[:cntrl:]]'),
    type varchar(8) NOT NULL CHECK (type IN ('CHECKING', 'SAVINGS')),
    status varchar(6) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    balance numeric(12,2) NOT NULL DEFAULT 0 CHECK (balance BETWEEN 0 AND 9999999999.99),
    currency varchar(3) NOT NULL DEFAULT 'USD' CHECK (currency = 'USD'),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    seed_key varchar(40) UNIQUE
);
CREATE INDEX accounts_owner_created_idx ON accounts(user_id, created_at, id);
