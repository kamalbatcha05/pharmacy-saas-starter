package com.pharmacysaas.inventory;

import com.pharmacysaas.security.UserPrincipal;
import com.pharmacysaas.medicine.MedicineUnits;
import com.pharmacysaas.tenant.WorkspaceService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class InventoryService {
    private final JdbcTemplate jdbc;
    private final WorkspaceService workspaceService;

    public InventoryService(JdbcTemplate jdbc, WorkspaceService workspaceService) {
        this.jdbc = jdbc;
        this.workspaceService = workspaceService;
    }

    @Transactional
    public BatchView receive(UserPrincipal actor, InventoryController.BatchRequest request) {
        workspaceService.requireActiveShop(actor, request.shopId());
        UUID tenantId = tenantForShop(actor, request.shopId());
        if (request.expiryDate().isBefore(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot receive an already-expired batch");
        }
        if (request.manufacturingDate() != null && request.manufacturingDate().isAfter(request.expiryDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Manufacturing date must be on or before the expiry date");
        }
        if (request.mrp().compareTo(request.sellingPrice()) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MRP cannot be lower than the selling price");
        }
        int unitsPerPack = requireMedicineInTenant(tenantId, request.medicineId());
        requireSupplierInTenant(tenantId, request.supplierId());
        int receivedUnits = multiplyQuantity(request.quantity(), unitsPerPack);
        UUID batchId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO inventory_batches(
                    id, tenant_id, shop_id, medicine_id, supplier_id, batch_number,
                    manufacturing_date, expiry_date, purchase_price, selling_price, mrp,
                    gst_percent, quantity_received, available_quantity
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, batchId, tenantId, request.shopId(), request.medicineId(), request.supplierId(),
                request.batchNumber().trim(), request.manufacturingDate(), request.expiryDate(),
                request.purchasePrice(), request.sellingPrice(), request.mrp(), request.gstPercent(),
                receivedUnits, receivedUnits);

        jdbc.update("""
                INSERT INTO stock_movements(
                    id, tenant_id, shop_id, batch_id, movement_type, quantity_delta,
                    reference_type, reference_id, note, created_by
                ) VALUES (?, ?, ?, ?, 'RECEIPT', ?, 'MANUAL_RECEIPT', ?, ?, ?)
                """, UUID.randomUUID(), tenantId, request.shopId(), batchId, receivedUnits,
                batchId, "Initial stock received for batch " + request.batchNumber().trim(), actor.id());
        return findBatch(actor, batchId);
    }

    public List<BatchView> list(UserPrincipal actor, UUID requestedShopId, UUID requestedTenantId) {
        List<UUID> shopIds = sortedShopIds(visibleActiveShopIds(actor, requestedShopId, requestedTenantId));
        if (shopIds.isEmpty()) return List.of();
        String placeholders = shopIds.stream().map(ignored -> "?").collect(Collectors.joining(","));
        return jdbc.query("""
                SELECT ib.id, ib.shop_id, s.name AS shop_name, ib.medicine_id, m.name AS medicine_name,
                       m.dosage_form, m.pack_size, m.units_per_pack,
                       ib.batch_number, ib.manufacturing_date, ib.expiry_date, ib.purchase_price,
                       ib.selling_price, ib.mrp, ib.gst_percent, ib.quantity_received,
                       ib.available_quantity, ib.created_at
                FROM inventory_batches ib
                JOIN shops s ON s.id = ib.shop_id AND s.tenant_id = ib.tenant_id
                JOIN medicines m ON m.id = ib.medicine_id AND m.tenant_id = ib.tenant_id
                WHERE ib.shop_id IN (%s)
                ORDER BY ib.expiry_date, s.name, m.name, ib.created_at
                """.formatted(placeholders), (rs, row) -> mapBatch(rs), shopIds.toArray());
    }

    public List<BatchView> expiring(UserPrincipal actor, UUID requestedShopId, UUID requestedTenantId, int withinDays) {
        int days = Math.min(Math.max(withinDays, 1), 365);
        List<UUID> shopIds = sortedShopIds(visibleActiveShopIds(actor, requestedShopId, requestedTenantId));
        if (shopIds.isEmpty()) return List.of();
        String placeholders = shopIds.stream().map(ignored -> "?").collect(Collectors.joining(","));
        return jdbc.query("""
                SELECT ib.id, ib.shop_id, s.name AS shop_name, ib.medicine_id, m.name AS medicine_name,
                       m.dosage_form, m.pack_size, m.units_per_pack,
                       ib.batch_number, ib.manufacturing_date, ib.expiry_date, ib.purchase_price,
                       ib.selling_price, ib.mrp, ib.gst_percent, ib.quantity_received,
                       ib.available_quantity, ib.created_at
                FROM inventory_batches ib
                JOIN shops s ON s.id = ib.shop_id AND s.tenant_id = ib.tenant_id
                JOIN medicines m ON m.id = ib.medicine_id AND m.tenant_id = ib.tenant_id
                WHERE ib.shop_id IN (%s) AND ib.available_quantity > 0
                  AND ib.expiry_date BETWEEN CURRENT_DATE AND CURRENT_DATE + ?
                ORDER BY ib.expiry_date, s.name, m.name
                """.formatted(placeholders), (rs, row) -> mapBatch(rs),
                appendDays(shopIds, days));
    }

    private BatchView findBatch(UserPrincipal actor, UUID batchId) {
        List<BatchView> batches = jdbc.query("""
                SELECT ib.id, ib.shop_id, s.name AS shop_name, ib.medicine_id, m.name AS medicine_name,
                       m.dosage_form, m.pack_size, m.units_per_pack,
                       ib.batch_number, ib.manufacturing_date, ib.expiry_date, ib.purchase_price,
                       ib.selling_price, ib.mrp, ib.gst_percent, ib.quantity_received,
                       ib.available_quantity, ib.created_at
                FROM inventory_batches ib
                JOIN shops s ON s.id = ib.shop_id AND s.tenant_id = ib.tenant_id
                JOIN medicines m ON m.id = ib.medicine_id AND m.tenant_id = ib.tenant_id
                WHERE ib.id = ? AND ib.tenant_id = ?
                """, (rs, row) -> mapBatch(rs), batchId, actor.tenantId());
        if (batches.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Received batch could not be loaded");
        }
        return batches.getFirst();
    }

    private Set<UUID> visibleActiveShopIds(UserPrincipal actor, UUID requestedShopId, UUID requestedTenantId) {
        UUID tenantId = workspaceService.tenantIdFor(actor, requestedTenantId);
        if (requestedShopId != null) {
            workspaceService.requireActiveShop(actor, requestedShopId);
            UUID shopTenantId = jdbc.queryForObject("SELECT tenant_id FROM shops WHERE id = ?", UUID.class,
                    requestedShopId);
            if (!shopTenantId.equals(tenantId)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
            }
            return Set.of(requestedShopId);
        }
        boolean shopScopedUser = !actor.roles().contains("ADMIN") && !actor.roles().contains("SUPERADMIN");
        String shopScope = shopScopedUser
                ? " AND s.id IN (SELECT shop_id FROM user_shop_access WHERE user_id = ?)"
                : "";
        Object[] arguments = shopScopedUser
                ? new Object[]{tenantId, actor.id()}
                : new Object[]{tenantId};
        return Set.copyOf(jdbc.query("""
                SELECT s.id FROM shops s JOIN shop_subscriptions ss ON ss.shop_id = s.id
                WHERE s.tenant_id = ? AND ss.manually_locked = false
                  AND ss.starts_on <= CURRENT_DATE AND ss.expires_on >= CURRENT_DATE
                """ + shopScope, (rs, row) -> rs.getObject(1, UUID.class), arguments));
    }

    private UUID tenantForShop(UserPrincipal actor, UUID shopId) {
        UUID tenantId = jdbc.queryForObject("SELECT tenant_id FROM shops WHERE id = ?", UUID.class, shopId);
        if (!actor.roles().contains("SUPERADMIN") && !tenantId.equals(actor.tenantId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        }
        return tenantId;
    }

    private int requireMedicineInTenant(UUID tenantId, UUID medicineId) {
        List<Integer> unitsPerPack = jdbc.query("""
                SELECT units_per_pack FROM medicines WHERE id = ? AND tenant_id = ? AND active = true
                """, (rs, row) -> rs.getInt(1), medicineId, tenantId);
        if (unitsPerPack.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Medicine not found in this tenant");
        }
        return unitsPerPack.getFirst();
    }

    private void requireSupplierInTenant(UUID tenantId, UUID supplierId) {
        if (supplierId == null) return;
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM suppliers WHERE id = ? AND tenant_id = ? AND active = true
                """, Integer.class, supplierId, tenantId);
        if (count == null || count != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier not found in this tenant");
        }
    }

    private static List<UUID> sortedShopIds(Set<UUID> shopIds) {
        return shopIds.stream().sorted().toList();
    }

    private static BatchView mapBatch(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new BatchView(rs.getObject("id", UUID.class), rs.getObject("shop_id", UUID.class),
                rs.getString("shop_name"), rs.getObject("medicine_id", UUID.class), rs.getString("medicine_name"),
                rs.getString("dosage_form"), rs.getString("pack_size"), rs.getInt("units_per_pack"),
                rs.getString("batch_number"), rs.getObject("manufacturing_date", LocalDate.class),
                rs.getObject("expiry_date", LocalDate.class), rs.getBigDecimal("purchase_price"),
                rs.getBigDecimal("selling_price"), rs.getBigDecimal("mrp"), rs.getBigDecimal("gst_percent"),
                rs.getInt("quantity_received"), rs.getInt("available_quantity"),
                rs.getTimestamp("created_at").toInstant());
    }

    private static Object[] appendDays(List<UUID> shopIds, int days) {
        Object[] parameters = new Object[shopIds.size() + 1];
        for (int index = 0; index < shopIds.size(); index++) parameters[index] = shopIds.get(index);
        parameters[shopIds.size()] = days;
        return parameters;
    }

    private static int multiplyQuantity(int quantity, int unitsPerPack) {
        try {
            return Math.multiplyExact(quantity, unitsPerPack);
        } catch (ArithmeticException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Received quantity exceeds the supported inventory limit");
        }
    }

    public record BatchView(UUID id, UUID shopId, String shopName, UUID medicineId, String medicineName,
                            String dosageForm, String packSize, int unitsPerPack,
                            String batchNumber, LocalDate manufacturingDate, LocalDate expiryDate,
                            java.math.BigDecimal purchasePrice, java.math.BigDecimal sellingPrice,
                            java.math.BigDecimal mrp, java.math.BigDecimal gstPercent,
                            int quantityReceived, int availableQuantity, java.time.Instant createdAt) {}
}
