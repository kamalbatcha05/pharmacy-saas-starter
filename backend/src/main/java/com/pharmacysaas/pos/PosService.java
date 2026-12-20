package com.pharmacysaas.pos;

import com.pharmacysaas.security.UserPrincipal;
import com.pharmacysaas.tenant.WorkspaceService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class PosService {
    private static final Set<String> POS_ROLES = Set.of("ADMIN", "SHOP_ADMIN", "PHARMACIST");
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999.99");

    private final JdbcTemplate jdbc;
    private final WorkspaceService workspaceService;

    public PosService(JdbcTemplate jdbc, WorkspaceService workspaceService) {
        this.jdbc = jdbc;
        this.workspaceService = workspaceService;
    }

    @Transactional
    public SaleView checkout(UserPrincipal actor, PosController.CheckoutRequest request) {
        requirePosRole(actor);
        requireShopAccess(actor, request.shopId());
        UUID tenantId = tenantForShop(actor, request.shopId());
        ShopPaymentSettings shop = shopPaymentSettings(request.shopId(), tenantId);
        String paymentMethod = request.paymentMethod().trim().toUpperCase();
        if (!paymentMethod.equals("CASH") && !paymentMethod.equals("UPI")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment method must be CASH or UPI");
        }
        if (paymentMethod.equals("UPI") && (shop.upiVpa() == null || shop.upiVpa().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Configure this shop's UPI ID before accepting UPI payments");
        }

        Map<CheckoutKey, Integer> quantities = new LinkedHashMap<>();
        for (PosController.CheckoutItem item : request.items()) {
            try {
                quantities.merge(new CheckoutKey(item.medicineId(), item.batchId(),
                                item.saleUnit().trim().toUpperCase()),
                        item.quantity(), Math::addExact);
            } catch (ArithmeticException exception) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Requested quantity is too large");
            }
        }

        List<AllocatedLine> allocatedLines = new ArrayList<>();
        Map<UUID, Integer> allocatedByBatch = new LinkedHashMap<>();
        BigDecimal subtotal = ZERO;
        BigDecimal taxAmount = ZERO;
        BigDecimal totalAmount = ZERO;

        for (Map.Entry<CheckoutKey, Integer> requestedItem : quantities.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(java.util.Comparator
                        .comparing(CheckoutKey::medicineId)
                        .thenComparing(key -> key.batchId() == null)
                        .thenComparing(key -> key.batchId() == null ? "" : key.batchId().toString())
                            .thenComparing(CheckoutKey::saleUnit)))
                .toList()) {
            CheckoutKey checkoutKey = requestedItem.getKey();
            List<BatchStock> batches = lockEligibleBatches(tenantId, request.shopId(),
                    checkoutKey.medicineId());
            if (checkoutKey.batchId() != null) {
                batches = batches.stream().filter(batch -> batch.id().equals(checkoutKey.batchId())).toList();
            }
            int remaining = requestedItem.getValue();
            int unitsPerSale = 0;
            for (BatchStock batch : batches) {
                if (remaining == 0) break;
                validateSaleUnit(checkoutKey.saleUnit(), batch.unitsPerPack());
                if (unitsPerSale == 0) {
                    unitsPerSale = checkoutKey.saleUnit().equals("TABLET") ? 1 : batch.unitsPerPack();
                }
                BigDecimal saleUnitPrice = pricePerSaleUnit(batch.sellingPrice(),
                        checkoutKey.saleUnit(), batch.unitsPerPack());
                int currentlyAllocated = allocatedByBatch.getOrDefault(batch.id(), 0);
                int available = batch.availableQuantity() - currentlyAllocated;
                if (available <= 0) continue;
                int availableSaleUnits = available / unitsPerSale;
                int quantity = Math.min(remaining, availableSaleUnits);
                if (quantity <= 0) continue;
                int stockQuantity = multiplyQuantity(quantity, unitsPerSale);
                BigDecimal lineTotal = saleUnitPrice.multiply(BigDecimal.valueOf(quantity))
                        .setScale(2, RoundingMode.HALF_UP);
                BigDecimal lineTax = calculateIncludedTax(lineTotal, batch.gstPercent());
                BigDecimal lineSubtotal = lineTotal.subtract(lineTax);
                allocatedLines.add(new AllocatedLine(batch, quantity, stockQuantity, unitsPerSale,
                        checkoutKey.saleUnit(), saleUnitPrice, lineSubtotal, lineTax, lineTotal));
                allocatedByBatch.merge(batch.id(), stockQuantity, Integer::sum);
                subtotal = subtotal.add(lineSubtotal);
                taxAmount = taxAmount.add(lineTax);
                totalAmount = totalAmount.add(lineTotal);
                if (totalAmount.compareTo(MAX_AMOUNT) > 0) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sale total exceeds the supported limit");
                }
                remaining -= quantity;
            }
            if (remaining > 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        checkoutKey.batchId() == null
                                ? "Insufficient in-date stock for product " + checkoutKey.medicineId()
                                : "Insufficient in-date stock in the selected batch " + checkoutKey.batchId());
            }
        }

        subtotal = subtotal.setScale(2, RoundingMode.HALF_UP);
        taxAmount = taxAmount.setScale(2, RoundingMode.HALF_UP);
        totalAmount = totalAmount.setScale(2, RoundingMode.HALF_UP);
        UUID saleId = UUID.randomUUID();
        String invoiceNumber = invoiceNumber(shop.code());
        String paymentStatus = paymentMethod.equals("CASH") ? "PAID" : "PENDING";

        jdbc.update("""
                INSERT INTO sales(
                    id, tenant_id, shop_id, invoice_number, customer_name, customer_phone,
                    subtotal, tax_amount, total_amount, payment_method, payment_status, created_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, saleId, tenantId, request.shopId(), invoiceNumber, blankToNull(request.customerName()),
                blankToNull(request.customerPhone()), subtotal, taxAmount, totalAmount, paymentMethod,
                paymentStatus, actor.id());

        for (AllocatedLine line : allocatedLines) {
            int updated = jdbc.update("""
                    UPDATE inventory_batches
                    SET available_quantity = available_quantity - ?
                    WHERE id = ? AND tenant_id = ? AND shop_id = ? AND available_quantity >= ?
                    """, line.stockQuantity(), line.batch().id(), tenantId, request.shopId(), line.stockQuantity());
            if (updated != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Stock changed during checkout. Please review the cart and try again.");
            }
            jdbc.update("""
                    INSERT INTO sale_items(
                        id, sale_id, tenant_id, shop_id, medicine_id, batch_id, product_name, batch_number,
                        quantity, unit_price, gst_percent, subtotal, tax_amount, line_total,
                        sale_unit, units_per_sale
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), saleId, tenantId, request.shopId(), line.batch().medicineId(),
                    line.batch().id(), line.batch().medicineName(), line.batch().batchNumber(), line.quantity(),
                    line.unitPrice(), line.batch().gstPercent(), line.subtotal(), line.taxAmount(),
                    line.total(), line.saleUnit(), line.unitsPerSale());
            jdbc.update("""
                    INSERT INTO stock_movements(
                        id, tenant_id, shop_id, batch_id, movement_type, quantity_delta,
                        reference_type, reference_id, note, created_by
                    ) VALUES (?, ?, ?, ?, 'SALE', ?, 'SALE', ?, ?, ?)
                    """, UUID.randomUUID(), tenantId, request.shopId(), line.batch().id(), -line.stockQuantity(),
                    saleId, "POS invoice " + invoiceNumber, actor.id());
        }

        return getSale(actor, request.shopId(), saleId);
    }

    public List<SaleSummary> listRecent(UserPrincipal actor, UUID shopId) {
        requirePosRole(actor);
        requireShopAccess(actor, shopId);
        UUID tenantId = tenantForShop(actor, shopId);
        return jdbc.query("""
                SELECT id, invoice_number, customer_name, customer_phone, total_amount,
                       payment_method, payment_status, created_at
                FROM sales
                WHERE tenant_id = ? AND shop_id = ?
                ORDER BY created_at DESC
                LIMIT 30
                """, (rs, row) -> new SaleSummary(rs.getObject("id", UUID.class), shopId,
                rs.getString("invoice_number"), rs.getString("customer_name"), rs.getString("customer_phone"),
                rs.getBigDecimal("total_amount"), rs.getString("payment_method"),
                rs.getString("payment_status"), rs.getTimestamp("created_at").toInstant()),
                tenantId, shopId);
    }

    public SaleView getSale(UserPrincipal actor, UUID shopId, UUID saleId) {
        requirePosRole(actor);
        requireShopAccess(actor, shopId);
        UUID tenantId = tenantForShop(actor, shopId);
        List<SaleHeader> sales = jdbc.query("""
                SELECT s.id, s.shop_id, sh.name AS shop_name, s.invoice_number, s.customer_name,
                       s.customer_phone, s.subtotal, s.tax_amount, s.total_amount, s.payment_method,
                       s.payment_status, sh.upi_vpa, s.created_at
                FROM sales s
                JOIN shops sh ON sh.id = s.shop_id AND sh.tenant_id = s.tenant_id
                WHERE s.id = ? AND s.tenant_id = ? AND s.shop_id = ?
                """, (rs, row) -> new SaleHeader(rs.getObject("id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getString("shop_name"), rs.getString("invoice_number"),
                rs.getString("customer_name"), rs.getString("customer_phone"), rs.getBigDecimal("subtotal"),
                rs.getBigDecimal("tax_amount"), rs.getBigDecimal("total_amount"), rs.getString("payment_method"),
                rs.getString("payment_status"), rs.getString("upi_vpa"),
                rs.getTimestamp("created_at").toInstant()), saleId, tenantId, shopId);
        if (sales.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sale not found");
        }
        SaleHeader sale = sales.getFirst();
        List<SaleItemView> items = jdbc.query("""
                SELECT id, medicine_id, product_name, batch_number, quantity, unit_price,
                       gst_percent, subtotal, tax_amount, line_total, sale_unit, units_per_sale
                FROM sale_items
                WHERE sale_id = ? AND tenant_id = ? AND shop_id = ?
                ORDER BY product_name, batch_number
                """, (rs, row) -> new SaleItemView(rs.getObject("id", UUID.class),
                rs.getObject("medicine_id", UUID.class), rs.getString("product_name"),
                rs.getString("batch_number"), rs.getInt("quantity"), rs.getBigDecimal("unit_price"),
                rs.getBigDecimal("gst_percent"), rs.getBigDecimal("subtotal"),
                rs.getBigDecimal("tax_amount"), rs.getBigDecimal("line_total"),
                rs.getString("sale_unit"), rs.getInt("units_per_sale")), saleId, tenantId, shopId);
        String upiUri = sale.paymentMethod().equals("UPI") && sale.upiVpa() != null
                ? upiUri(sale.upiVpa(), sale.shopName(), sale.totalAmount(), sale.invoiceNumber())
                : null;
        return new SaleView(sale.id(), sale.shopId(), sale.shopName(), sale.invoiceNumber(),
                sale.customerName(), sale.customerPhone(), sale.subtotal(), sale.taxAmount(),
                sale.totalAmount(), sale.paymentMethod(), sale.paymentStatus(), upiUri,
                sale.createdAt(), items);
    }

    @Transactional
    public SaleView confirmUpiPayment(UserPrincipal actor, UUID shopId, UUID saleId) {
        SaleView sale = getSale(actor, shopId, saleId);
        if (!sale.paymentMethod().equals("UPI")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only UPI sales can be confirmed");
        }
        if (sale.paymentStatus().equals("PENDING")) {
            int updated = jdbc.update("""
                    UPDATE sales SET payment_status = 'PAID'
                    WHERE id = ? AND shop_id = ? AND tenant_id = ? AND payment_status = 'PENDING'
                    """, saleId, shopId, tenantForShop(actor, shopId));
            if (updated != 1) {
                SaleView current = getSale(actor, shopId, saleId);
                if (!current.paymentStatus().equals("PAID")) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "The sale payment status has changed");
                }
                return current;
            }
        }
        return getSale(actor, shopId, saleId);
    }

    @Transactional
    public SaleView cancelPendingUpiSale(UserPrincipal actor, UUID shopId, UUID saleId) {
        SaleView sale = getSale(actor, shopId, saleId);
        if (!sale.paymentMethod().equals("UPI") || !sale.paymentStatus().equals("PENDING")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only pending UPI sales can be cancelled");
        }
        UUID tenantId = tenantForShop(actor, shopId);
        int updated = jdbc.update("""
                UPDATE sales SET payment_status = 'CANCELLED'
                WHERE id = ? AND shop_id = ? AND tenant_id = ? AND payment_status = 'PENDING'
                """, saleId, shopId, tenantId);
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The sale payment status has changed");
        }
        List<CancelledLine> items = jdbc.query("""
                SELECT batch_id, medicine_id, batch_number, quantity, units_per_sale
                FROM sale_items
                WHERE sale_id = ? AND tenant_id = ? AND shop_id = ?
                """, (rs, row) -> new CancelledLine(rs.getObject("batch_id", UUID.class),
                rs.getObject("medicine_id", UUID.class), rs.getString("batch_number"),
                multiplyQuantity(rs.getInt("quantity"), rs.getInt("units_per_sale"))),
                saleId, tenantId, shopId);
        for (CancelledLine item : items) {
            int restored = jdbc.update("""
                    UPDATE inventory_batches
                    SET available_quantity = available_quantity + ?
                    WHERE id = ? AND tenant_id = ? AND shop_id = ? AND medicine_id = ?
                    """, item.quantity(), item.batchId(), tenantId, shopId, item.medicineId());
            if (restored != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Could not restore a batch while cancelling the sale");
            }
            jdbc.update("""
                    INSERT INTO stock_movements(
                        id, tenant_id, shop_id, batch_id, movement_type, quantity_delta,
                        reference_type, reference_id, note, created_by
                    ) VALUES (?, ?, ?, ?, 'SALE_CANCEL', ?, 'SALE', ?, ?, ?)
                    """, UUID.randomUUID(), tenantId, shopId, item.batchId(), item.quantity(),
                    saleId, "Cancelled unpaid UPI invoice " + sale.invoiceNumber(), actor.id());
        }
        return getSale(actor, shopId, saleId);
    }

    private List<BatchStock> lockEligibleBatches(UUID tenantId, UUID shopId, UUID medicineId) {
        return jdbc.query("""
                SELECT ib.id, ib.medicine_id, m.name AS medicine_name, ib.batch_number,
                       ib.selling_price, ib.gst_percent, ib.available_quantity, m.units_per_pack
                FROM inventory_batches ib
                JOIN medicines m ON m.id = ib.medicine_id AND m.tenant_id = ib.tenant_id
                WHERE ib.tenant_id = ? AND ib.shop_id = ? AND ib.medicine_id = ?
                  AND ib.expiry_date >= CURRENT_DATE AND ib.available_quantity > 0 AND m.active = true
                ORDER BY ib.expiry_date, ib.created_at, ib.id
                FOR UPDATE OF ib
                """, (rs, row) -> new BatchStock(rs.getObject("id", UUID.class),
                rs.getObject("medicine_id", UUID.class), rs.getString("medicine_name"),
                rs.getString("batch_number"), rs.getBigDecimal("selling_price"),
                rs.getBigDecimal("gst_percent"), rs.getInt("available_quantity"),
                rs.getInt("units_per_pack")), tenantId, shopId, medicineId);
    }

    private static void validateSaleUnit(String saleUnit, int unitsPerPack) {
        boolean valid = switch (saleUnit) {
            case "TABLET" -> unitsPerPack > 1;
            case "STRIP" -> unitsPerPack > 1;
            case "PACK" -> unitsPerPack == 1;
            default -> false;
        };
        if (!valid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Sale unit does not match the product's configured pack size");
        }
    }

    static BigDecimal pricePerSaleUnit(BigDecimal packPrice, String saleUnit, int unitsPerPack) {
        return saleUnit.equals("TABLET")
                ? packPrice.divide(BigDecimal.valueOf(unitsPerPack), 4, RoundingMode.HALF_UP)
                : packPrice;
    }

    private static int multiplyQuantity(int quantity, int factor) {
        try {
            return Math.multiplyExact(quantity, factor);
        } catch (ArithmeticException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Requested quantity is too large");
        }
    }

    private void requireShopAccess(UserPrincipal actor, UUID shopId) {
        workspaceService.requireActiveShop(actor, shopId);
        if (!actor.roles().contains("ADMIN")) {
            Integer count = jdbc.queryForObject("""
                    SELECT count(*) FROM user_shop_access
                    WHERE user_id = ? AND shop_id = ?
                    """, Integer.class, actor.id(), shopId);
            if (count == null || count != 1) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "You are not assigned to this shop");
            }
        }
    }

    private UUID tenantForShop(UserPrincipal actor, UUID shopId) {
        List<UUID> tenantIds = jdbc.query(
                "SELECT tenant_id FROM shops WHERE id = ?",
                (rs, row) -> rs.getObject(1, UUID.class), shopId);
        if (tenantIds.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        UUID tenantId = tenantIds.getFirst();
        if (!tenantId.equals(actor.tenantId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        }
        return tenantId;
    }

    private ShopPaymentSettings shopPaymentSettings(UUID shopId, UUID tenantId) {
        return jdbc.queryForObject("""
                SELECT code, upi_vpa FROM shops WHERE id = ? AND tenant_id = ?
                """, (rs, row) -> new ShopPaymentSettings(rs.getString("code"), rs.getString("upi_vpa")),
                shopId, tenantId);
    }

    private static void requirePosRole(UserPrincipal actor) {
        if (actor.tenantId() == null || actor.roles().stream().noneMatch(POS_ROLES::contains)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Tenant Admin, Shop Admin, or Pharmacist access is required for POS");
        }
    }

    private static BigDecimal calculateIncludedTax(BigDecimal gross, BigDecimal gstPercent) {
        if (gstPercent.signum() == 0) return ZERO;
        return gross.multiply(gstPercent)
                .divide(new BigDecimal("100").add(gstPercent), 2, RoundingMode.HALF_UP);
    }

    private static String invoiceNumber(String shopCode) {
        String date = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        String safeShopCode = shopCode.length() > 16 ? shopCode.substring(0, 16) : shopCode;
        return "INV-" + safeShopCode + "-" + date + "-" + suffix;
    }

    private static String upiUri(String vpa, String shopName, BigDecimal amount, String invoiceNumber) {
        return "upi://pay?pa=" + encode(vpa) + "&pn=" + encode(shopName) + "&am="
                + amount.setScale(2, RoundingMode.HALF_UP).toPlainString()
                + "&cu=INR&tn=" + encode(invoiceNumber);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record ShopPaymentSettings(String code, String upiVpa) {}
    private record CheckoutKey(UUID medicineId, UUID batchId, String saleUnit) {}
    private record BatchStock(UUID id, UUID medicineId, String medicineName, String batchNumber,
                              BigDecimal sellingPrice, BigDecimal gstPercent, int availableQuantity,
                              int unitsPerPack) {}
    private record AllocatedLine(BatchStock batch, int quantity, int stockQuantity, int unitsPerSale,
                                 String saleUnit, BigDecimal unitPrice, BigDecimal subtotal,
                                 BigDecimal taxAmount, BigDecimal total) {}
    private record SaleHeader(UUID id, UUID shopId, String shopName, String invoiceNumber,
                              String customerName, String customerPhone, BigDecimal subtotal,
                              BigDecimal taxAmount, BigDecimal totalAmount, String paymentMethod,
                              String paymentStatus, String upiVpa, Instant createdAt) {}
    private record CancelledLine(UUID batchId, UUID medicineId, String batchNumber, int quantity) {}

    public record SaleSummary(UUID id, UUID shopId, String invoiceNumber, String customerName, String customerPhone,
                              BigDecimal totalAmount, String paymentMethod, String paymentStatus, Instant createdAt) {}
    public record SaleItemView(UUID id, UUID medicineId, String productName, String batchNumber, int quantity,
                               BigDecimal unitPrice, BigDecimal gstPercent, BigDecimal subtotal,
                               BigDecimal taxAmount, BigDecimal lineTotal, String saleUnit, int unitsPerSale) {}
    public record SaleView(UUID id, UUID shopId, String shopName, String invoiceNumber,
                           String customerName, String customerPhone, BigDecimal subtotal,
                           BigDecimal taxAmount, BigDecimal totalAmount, String paymentMethod,
                           String paymentStatus, String upiUri, Instant createdAt, List<SaleItemView> items) {}
}
