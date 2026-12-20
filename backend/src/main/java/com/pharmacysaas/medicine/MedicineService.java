package com.pharmacysaas.medicine;

import com.pharmacysaas.security.UserPrincipal;
import com.pharmacysaas.tenant.WorkspaceService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class MedicineService {
    private final JdbcTemplate jdbc;
    private final WorkspaceService workspaceService;

    public MedicineService(JdbcTemplate jdbc, WorkspaceService workspaceService) {
        this.jdbc = jdbc;
        this.workspaceService = workspaceService;
    }

    @Transactional
    public MedicineView create(UserPrincipal actor, MedicineController.MedicineRequest request) {
        UUID tenantId = requireTenant(actor);
        UUID medicineId = UUID.randomUUID();
        String barcode = request.barcode() == null || request.barcode().isBlank()
                ? internalBarcode()
                : request.barcode().trim();
        String barcodeType = request.barcode() == null || request.barcode().isBlank()
                ? "CODE128"
                : "EXTERNAL";
        Integer barcodeExists = jdbc.queryForObject("""
                SELECT count(*) FROM medicine_barcodes WHERE tenant_id = ? AND barcode = ?
                """, Integer.class, tenantId, barcode);
        if (barcodeExists != null && barcodeExists > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Barcode is already assigned to a product");
        }

        jdbc.update("""
                INSERT INTO medicines(
                    id, tenant_id, name, generic_name, strength, dosage_form, pack_size,
                    hsn_code, gst_percent, prescription_required, units_per_pack
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, medicineId, tenantId, request.name().trim(), blankToNull(request.genericName()),
                blankToNull(request.strength()), blankToNull(request.dosageForm()), blankToNull(request.packSize()),
                blankToNull(request.hsnCode()), request.gstPercent() == null ? BigDecimal.ZERO : request.gstPercent(),
                request.prescriptionRequired(),
                unitsPerPack(request.dosageForm(), request.packSize()));
        jdbc.update("""
                INSERT INTO medicine_barcodes(id, tenant_id, medicine_id, barcode, barcode_type)
                VALUES (?, ?, ?, ?, ?)
                """, UUID.randomUUID(), tenantId, medicineId, barcode, barcodeType);
        return new MedicineView(medicineId, request.name().trim(), blankToNull(request.genericName()),
                blankToNull(request.strength()), blankToNull(request.dosageForm()), blankToNull(request.packSize()),
                blankToNull(request.hsnCode()), request.gstPercent() == null ? BigDecimal.ZERO : request.gstPercent(),
                request.prescriptionRequired(), barcode, barcodeType,
                unitsPerPack(request.dosageForm(), request.packSize()));
    }

    public List<MedicineView> list(UserPrincipal actor, UUID requestedTenantId) {
        UUID tenantId = workspaceService.tenantIdFor(actor, requestedTenantId);
        return jdbc.query("""
                SELECT m.id, m.name, m.generic_name, m.strength, m.dosage_form, m.pack_size,
                       m.hsn_code, m.gst_percent, m.prescription_required, m.units_per_pack,
                       b.barcode, b.barcode_type
                FROM medicines m
                LEFT JOIN medicine_barcodes b ON b.medicine_id = m.id AND b.tenant_id = m.tenant_id
                WHERE m.tenant_id = ? AND m.active = true
                ORDER BY lower(m.name), m.id
                """, (rs, row) -> new MedicineView(
                rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("generic_name"),
                rs.getString("strength"), rs.getString("dosage_form"), rs.getString("pack_size"),
                rs.getString("hsn_code"), rs.getBigDecimal("gst_percent"),
                rs.getBoolean("prescription_required"), rs.getString("barcode"), rs.getString("barcode_type"),
                rs.getInt("units_per_pack")),
                tenantId);
    }

    public MedicineView get(UserPrincipal actor, UUID medicineId) {
        UUID tenantId = requireTenant(actor);
        List<MedicineView> medicines = jdbc.query("""
                SELECT m.id, m.name, m.generic_name, m.strength, m.dosage_form, m.pack_size,
                       m.hsn_code, m.gst_percent, m.prescription_required, m.units_per_pack,
                       b.barcode, b.barcode_type
                FROM medicines m
                LEFT JOIN medicine_barcodes b ON b.medicine_id = m.id AND b.tenant_id = m.tenant_id
                WHERE m.id = ? AND m.tenant_id = ? AND m.active = true
                """, (rs, row) -> new MedicineView(
                rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("generic_name"),
                rs.getString("strength"), rs.getString("dosage_form"), rs.getString("pack_size"),
                rs.getString("hsn_code"), rs.getBigDecimal("gst_percent"),
                rs.getBoolean("prescription_required"), rs.getString("barcode"), rs.getString("barcode_type"),
                rs.getInt("units_per_pack")),
                medicineId, tenantId);
        if (medicines.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Medicine not found");
        }
        return medicines.getFirst();
    }

    public BarcodeLookup lookupBarcode(UserPrincipal actor, String barcode, UUID shopId) {
        workspaceService.requireActiveShop(actor, shopId);
        UUID tenantId = tenantForShop(actor, shopId);
        List<BarcodeLookup> products = jdbc.query("""
                SELECT m.id, m.name, m.generic_name, m.strength, m.dosage_form, m.pack_size,
                       m.hsn_code, m.gst_percent, m.prescription_required, m.units_per_pack,
                       b.barcode, b.barcode_type,
                       COALESCE(sum(ib.available_quantity) FILTER (
                           WHERE ib.expiry_date >= CURRENT_DATE AND ib.available_quantity > 0
                       ), 0) AS available_quantity,
                       (SELECT ib2.selling_price
                        FROM inventory_batches ib2
                        WHERE ib2.tenant_id = m.tenant_id AND ib2.shop_id = ?
                          AND ib2.medicine_id = m.id AND ib2.expiry_date >= CURRENT_DATE
                          AND ib2.available_quantity > 0
                        ORDER BY ib2.expiry_date, ib2.created_at
                        LIMIT 1) AS selling_price
                FROM medicine_barcodes b
                JOIN medicines m ON m.id = b.medicine_id AND m.tenant_id = b.tenant_id
                LEFT JOIN inventory_batches ib ON ib.tenant_id = m.tenant_id
                    AND ib.shop_id = ? AND ib.medicine_id = m.id
                WHERE b.tenant_id = ? AND b.barcode = ? AND m.active = true
                GROUP BY m.id, b.barcode, b.barcode_type
                """, (rs, row) -> new BarcodeLookup(
                new MedicineView(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getString("generic_name"), rs.getString("strength"), rs.getString("dosage_form"),
                        rs.getString("pack_size"), rs.getString("hsn_code"), rs.getBigDecimal("gst_percent"),
                        rs.getBoolean("prescription_required"), rs.getString("barcode"), rs.getString("barcode_type"),
                        rs.getInt("units_per_pack")),
                rs.getInt("available_quantity"), rs.getBigDecimal("selling_price")), shopId, shopId, tenantId,
                barcode.trim());
        if (products.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Barcode was not found in this tenant");
        }
        return products.getFirst();
    }

    private UUID tenantForShop(UserPrincipal actor, UUID shopId) {
        UUID tenantId = jdbc.queryForObject("SELECT tenant_id FROM shops WHERE id = ?", UUID.class, shopId);
        if (!actor.roles().contains("SUPERADMIN") && !tenantId.equals(actor.tenantId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        }
        return tenantId;
    }

    private static UUID requireTenant(UserPrincipal actor) {
        if (actor.tenantId() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tenant access required");
        }
        return actor.tenantId();
    }

    private static String internalBarcode() {
        return "MS" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static int unitsPerPack(String dosageForm, String packSize) {
        try {
            return MedicineUnits.unitsPerPack(dosageForm, packSize);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        }
    }

    public record MedicineView(UUID id, String name, String genericName, String strength, String dosageForm,
                               String packSize, String hsnCode, BigDecimal gstPercent,
                               boolean prescriptionRequired, String barcode, String barcodeType,
                               int unitsPerPack) {}
    public record BarcodeLookup(MedicineView medicine, int availableQuantity, BigDecimal sellingPrice) {}
}
