package com.pharmacysaas.tenant;

import com.pharmacysaas.security.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class WorkspaceService {
    private final JdbcTemplate jdbc;

    public WorkspaceService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public WorkspaceView load(UserPrincipal actor, UUID requestedTenantId) {
        UUID tenantId = tenantIdFor(actor, requestedTenantId);
        TenantSummary tenant;
        try {
            tenant = jdbc.queryForObject("SELECT id, name FROM tenants WHERE id = ?",
                    (rs, row) -> new TenantSummary(rs.getObject("id", UUID.class), rs.getString("name")), tenantId);
        } catch (org.springframework.dao.EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Tenant not found");
        }

        boolean shopScopedUser = actor.tenantId() != null
                && !actor.roles().contains("ADMIN") && !actor.roles().contains("SUPERADMIN");
        String shopScope = shopScopedUser
                ? " AND s.id IN (SELECT shop_id FROM user_shop_access WHERE user_id = ?)"
                : "";
        Object[] shopArguments = shopScopedUser
                ? new Object[]{tenantId, actor.id()}
                : new Object[]{tenantId};
        List<ShopView> shops = jdbc.query("""
                SELECT s.id, s.name, s.code, s.address, s.upi_vpa, ss.plan_name, ss.starts_on, ss.expires_on,
                       CASE
                         WHEN ss.shop_id IS NULL THEN 'UNSUBSCRIBED'
                         WHEN ss.manually_locked THEN 'LOCKED'
                         WHEN ss.expires_on < CURRENT_DATE THEN 'EXPIRED'
                         WHEN ss.starts_on > CURRENT_DATE THEN 'PENDING'
                         ELSE 'ACTIVE'
                       END AS subscription_status
                FROM shops s
                LEFT JOIN shop_subscriptions ss ON ss.shop_id = s.id
                WHERE s.tenant_id = ?
                """ + shopScope + """
                ORDER BY s.name
                """, (rs, row) -> new ShopView(
                rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("code"),
                rs.getString("address"), rs.getString("upi_vpa"), rs.getString("plan_name"),
                rs.getObject("starts_on", LocalDate.class), rs.getObject("expires_on", LocalDate.class),
                rs.getString("subscription_status")), shopArguments);

        int medicineCount = jdbc.queryForObject(
                "SELECT count(*) FROM medicines WHERE tenant_id = ?", Integer.class, tenantId);
        String shopScopeFilter = shopScopedUser
                ? " AND s.id IN (SELECT shop_id FROM user_shop_access WHERE user_id = ?)"
                : "";
        Object[] scopedArguments = shopScopedUser
                ? new Object[]{tenantId, actor.id()}
                : new Object[]{tenantId};
        long stockUnits = jdbc.queryForObject("""
                SELECT COALESCE(sum(ib.available_quantity), 0)
                FROM inventory_batches ib JOIN shops s ON s.id = ib.shop_id
                WHERE s.tenant_id = ?
                """ + shopScopeFilter, Long.class, scopedArguments);
        int expiringBatchCount = jdbc.queryForObject("""
                SELECT count(*)
                FROM inventory_batches ib JOIN shops s ON s.id = ib.shop_id
                WHERE s.tenant_id = ? AND ib.available_quantity > 0
                  AND ib.expiry_date BETWEEN CURRENT_DATE AND CURRENT_DATE + 90
                """ + shopScopeFilter, Integer.class, scopedArguments);
        int lockedShopCount = (int) shops.stream().filter(shop -> !shop.subscriptionStatus().equals("ACTIVE")).count();

        List<ExpiringBatchView> expiringBatches = jdbc.query("""
                SELECT s.id AS shop_id, s.name AS shop_name, m.name AS medicine_name,
                       ib.batch_number, ib.expiry_date, ib.available_quantity
                FROM inventory_batches ib
                JOIN shops s ON s.id = ib.shop_id
                JOIN medicines m ON m.id = ib.medicine_id
                WHERE s.tenant_id = ? AND ib.available_quantity > 0
                  AND ib.expiry_date BETWEEN CURRENT_DATE AND CURRENT_DATE + 90
                """ + shopScopeFilter + """
                ORDER BY ib.expiry_date, s.name, m.name
                LIMIT 10
                """, (rs, row) -> new ExpiringBatchView(rs.getObject("shop_id", UUID.class),
                rs.getString("shop_name"), rs.getString("medicine_name"), rs.getString("batch_number"),
                rs.getObject("expiry_date", LocalDate.class), rs.getInt("available_quantity")), scopedArguments);

        int activeShopCount = shops.size() - lockedShopCount;
        return new WorkspaceView(tenant.id(), tenant.name(), shops.size(), activeShopCount, lockedShopCount,
                medicineCount, stockUnits, expiringBatchCount, shops, expiringBatches);
    }

    public UUID tenantIdFor(UserPrincipal actor, UUID requestedTenantId) {
        if (actor.roles().contains("SUPERADMIN")) {
            if (requestedTenantId == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a tenant to view its workspace");
            }
            return requestedTenantId;
        }
        if (actor.tenantId() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tenant access required");
        }
        if (requestedTenantId != null && !requestedTenantId.equals(actor.tenantId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot access another tenant");
        }
        return actor.tenantId();
    }

    public void requireActiveShop(UserPrincipal actor, UUID shopId) {
        boolean superAdmin = actor.roles().contains("SUPERADMIN");
        if (!superAdmin && actor.tenantId() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tenant access required");
        }
        String query = """
                SELECT CASE
                         WHEN ss.shop_id IS NULL THEN 'UNSUBSCRIBED'
                         WHEN ss.manually_locked THEN 'LOCKED'
                         WHEN ss.expires_on < CURRENT_DATE THEN 'EXPIRED'
                         WHEN ss.starts_on > CURRENT_DATE THEN 'PENDING'
                         ELSE 'ACTIVE'
                       END
                FROM shops s
                LEFT JOIN shop_subscriptions ss ON ss.shop_id = s.id
                WHERE s.id = ?
                """ + (superAdmin ? "" : " AND s.tenant_id = ?");
        List<String> statuses = superAdmin
                ? jdbc.query(query, (rs, row) -> rs.getString(1), shopId)
                : jdbc.query(query, (rs, row) -> rs.getString(1), shopId, actor.tenantId());
        if (statuses.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        }
        if (!statuses.getFirst().equals("ACTIVE")) {
            throw new ResponseStatusException(HttpStatus.LOCKED,
                    "This shop is locked because it has no active subscription");
        }
        if (!superAdmin && !actor.roles().contains("ADMIN")) {
            Integer count = jdbc.queryForObject("""
                    SELECT count(*) FROM user_shop_access WHERE user_id = ? AND shop_id = ?
                    """, Integer.class, actor.id(), shopId);
            if (count == null || count != 1) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not assigned to this shop");
            }
        }
    }

    public Set<UUID> activeShopIds(UserPrincipal actor) {
        if (actor.roles().contains("SUPERADMIN")) {
            return Set.copyOf(jdbc.query("""
                    SELECT s.id FROM shops s JOIN shop_subscriptions ss ON ss.shop_id = s.id
                    WHERE ss.manually_locked = false AND ss.starts_on <= CURRENT_DATE
                      AND ss.expires_on >= CURRENT_DATE
                    """, (rs, row) -> rs.getObject(1, UUID.class)));
        }
        return Set.copyOf(jdbc.query("""
                SELECT s.id FROM shops s JOIN shop_subscriptions ss ON ss.shop_id = s.id
                WHERE s.tenant_id = ? AND ss.manually_locked = false AND ss.starts_on <= CURRENT_DATE
                  AND ss.expires_on >= CURRENT_DATE
                """, (rs, row) -> rs.getObject(1, UUID.class), actor.tenantId()));
    }

    public record WorkspaceView(UUID tenantId, String tenantName, int shopCount, int activeShopCount,
                                int lockedShopCount, int medicineCount, long stockUnits,
                                int expiringBatchCount, List<ShopView> shops,
                                List<ExpiringBatchView> expiringBatches) {}
    public record ShopView(UUID id, String name, String code, String address, String upiVpa, String planName,
                           LocalDate startsOn, LocalDate expiresOn, String subscriptionStatus) {}
    public record ExpiringBatchView(UUID shopId, String shopName, String medicineName, String batchNumber,
                                    LocalDate expiryDate, int availableQuantity) {}
    private record TenantSummary(UUID id, String name) {}
}
