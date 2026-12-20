CREATE TABLE shop_subscriptions (
    id UUID PRIMARY KEY,
    shop_id UUID NOT NULL UNIQUE REFERENCES shops(id),
    plan_name VARCHAR(100) NOT NULL,
    starts_on DATE NOT NULL,
    expires_on DATE NOT NULL,
    manually_locked BOOLEAN NOT NULL DEFAULT false,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (expires_on >= starts_on)
);
