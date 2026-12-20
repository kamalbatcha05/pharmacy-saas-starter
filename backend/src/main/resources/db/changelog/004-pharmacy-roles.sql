-- Remove deprecated role grants before deleting the role records.
DELETE FROM user_roles ur
USING roles r
WHERE ur.role_id = r.id
  AND r.code IN ('MANAGER', 'CASHIER');

DELETE FROM roles WHERE code IN ('MANAGER', 'CASHIER');

INSERT INTO roles(code) VALUES ('SHOP_ADMIN')
ON CONFLICT (code) DO NOTHING;
