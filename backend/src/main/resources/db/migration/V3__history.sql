ALTER TABLE accounts ADD CONSTRAINT accounts_id_owner_unique UNIQUE(id,user_id);
CREATE TABLE history (
    id uuid PRIMARY KEY,
    reference uuid NOT NULL,
    account_id varchar(10) NOT NULL,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    type varchar(12) NOT NULL CHECK(type IN ('DEPOSIT','WITHDRAWAL','TRANSFER_IN','TRANSFER_OUT')),
    amount numeric(12,2) NOT NULL CHECK(amount > 0 AND amount <= 9999999999.99),
    balance_after numeric(12,2) NOT NULL CHECK(balance_after BETWEEN 0 AND 9999999999.99),
    description varchar(40) NOT NULL DEFAULT '' CHECK(description !~ '[<>[:cntrl:]]'),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY(account_id,user_id) REFERENCES accounts(id,user_id) ON DELETE CASCADE,
    UNIQUE(reference,account_id)
);
CREATE INDEX history_owner_created_idx ON history(user_id,created_at DESC,id DESC);
CREATE INDEX history_account_created_idx ON history(account_id,created_at DESC,id DESC);
CREATE INDEX history_reference_idx ON history(reference);
CREATE TABLE activity_seed_markers (
    key varchar(40) PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now()
);
