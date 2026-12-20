package com.pharmacysaas.inventory;

import com.pharmacysaas.medicine.MedicineUnits;
import com.pharmacysaas.security.UserPrincipal;
import com.pharmacysaas.tenant.WorkspaceService;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class InventoryImportService {
    private static final int MAX_ROWS = 5_000;
    private static final List<String> REQUIRED_HEADERS = List.of(
            "product_name", "batch_number", "expiry_date", "purchase_price",
            "selling_price", "mrp", "gst_percent", "quantity");
    private static final List<String> ALL_HEADERS = List.of(
            "product_name", "barcode", "generic_name", "strength", "dosage_form", "pack_size",
            "hsn_code", "gst_percent", "prescription_required", "batch_number", "manufacturing_date",
            "expiry_date", "purchase_price", "selling_price", "mrp", "quantity");

    private final JdbcTemplate jdbc;
    private final WorkspaceService workspaceService;

    public InventoryImportService(JdbcTemplate jdbc, WorkspaceService workspaceService) {
        this.jdbc = jdbc;
        this.workspaceService = workspaceService;
    }

    @Transactional
    public ImportView importWorkbook(UserPrincipal actor, UUID shopId, MultipartFile file) {
        if (actor.tenantId() == null || !actor.roles().contains("ADMIN")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A tenant ADMIN role is required to import inventory");
        }
        workspaceService.requireActiveShop(actor, shopId);
        UUID tenantId = tenantForShop(actor, shopId);
        String filename = safeFilename(file.getOriginalFilename());
        if (!filename.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Upload an Excel workbook with the .xlsx extension");
        }
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The uploaded Excel file is empty");
        }

        List<ImportRow> rows = parse(file);
        UUID importId = UUID.randomUUID();
        String importedByName = jdbc.queryForObject("""
                SELECT full_name FROM app_users WHERE id = ? AND tenant_id = ? AND active = true
                """, String.class, actor.id(), tenantId);
        jdbc.update("""
                INSERT INTO inventory_imports(
                    id, tenant_id, shop_id, original_filename, row_count, products_created,
                    batches_created, units_received, imported_by, imported_by_name
                ) VALUES (?, ?, ?, ?, ?, 0, ?, ?, ?, ?)
                """, importId, tenantId, shopId, filename, rows.size(), rows.size(), 1L,
                actor.id(), importedByName);

        int productsCreated = 0;
        long unitsReceived = 0;
        for (ImportRow row : rows) {
            Product product = findOrCreateProduct(tenantId, row);
            if (product.created()) productsCreated++;
            int receivedUnits = multiplyQuantity(row.quantity(), product.unitsPerPack());
            try {
                unitsReceived = Math.addExact(unitsReceived, receivedUnits);
            } catch (ArithmeticException exception) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Total received inventory exceeds the supported limit");
            }

            UUID batchId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO inventory_batches(
                        id, tenant_id, shop_id, medicine_id, batch_number, manufacturing_date,
                        expiry_date, purchase_price, selling_price, mrp, gst_percent,
                        quantity_received, available_quantity
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, batchId, tenantId, shopId, product.id(), row.batchNumber(),
                    row.manufacturingDate(), row.expiryDate(), row.purchasePrice(), row.sellingPrice(),
                    row.mrp(), row.gstPercent(), receivedUnits, receivedUnits);
            jdbc.update("""
                    INSERT INTO stock_movements(
                        id, tenant_id, shop_id, batch_id, movement_type, quantity_delta,
                        reference_type, reference_id, note, created_by
                    ) VALUES (?, ?, ?, ?, 'RECEIPT', ?, 'EXCEL_IMPORT', ?, ?, ?)
                    """, UUID.randomUUID(), tenantId, shopId, batchId, receivedUnits, importId,
                    "Excel inventory import row " + row.spreadsheetRow(), actor.id());
            jdbc.update("""
                    INSERT INTO inventory_import_items(
                        id, tenant_id, import_id, batch_id, medicine_id, spreadsheet_row,
                        product_name, barcode, batch_number, quantity
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), tenantId, importId, batchId, product.id(),
                    row.spreadsheetRow(), product.name(), product.barcode(), row.batchNumber(), row.quantity());
        }
        jdbc.update("""
                UPDATE inventory_imports
                SET products_created = ?, units_received = ?
                WHERE id = ? AND tenant_id = ?
                """, productsCreated, unitsReceived, importId, tenantId);
        return get(importId, tenantId);
    }

    public List<ImportView> list(UserPrincipal actor, UUID requestedTenantId, UUID shopId) {
        UUID tenantId = workspaceService.tenantIdFor(actor, requestedTenantId);
        if (shopId != null) requireShopBelongsToTenant(tenantId, shopId);
        boolean scoped = actor.tenantId() != null
                && !actor.roles().contains("ADMIN") && !actor.roles().contains("SUPERADMIN");
        if (shopId != null && scoped) requireAssignedShop(actor, shopId);
        String shopFilter = shopId == null ? "" : " AND i.shop_id = ?";
        String assignmentFilter = shopId == null && scoped
                ? " AND i.shop_id IN (SELECT shop_id FROM user_shop_access WHERE user_id = ?)"
                : "";
        Object[] args = shopId == null
                ? scoped ? new Object[]{tenantId, actor.id()} : new Object[]{tenantId}
                : new Object[]{tenantId, shopId};
        return jdbc.query("""
                SELECT i.id, i.shop_id, s.name AS shop_name, i.original_filename, i.row_count,
                       i.products_created, i.batches_created, i.units_received, i.imported_by,
                       i.imported_by_name, i.created_at
                FROM inventory_imports i
                JOIN shops s ON s.id = i.shop_id AND s.tenant_id = i.tenant_id
                WHERE i.tenant_id = ?
                """ + shopFilter + assignmentFilter + " ORDER BY i.created_at DESC",
                (rs, row) -> mapImport(rs), args);
    }

    public ImportDetail get(UserPrincipal actor, UUID importId, UUID requestedTenantId) {
        UUID tenantId = workspaceService.tenantIdFor(actor, requestedTenantId);
        List<ImportView> imports = jdbc.query("""
                SELECT i.id, i.shop_id, s.name AS shop_name, i.original_filename, i.row_count,
                       i.products_created, i.batches_created, i.units_received, i.imported_by,
                       i.imported_by_name, i.created_at
                FROM inventory_imports i
                JOIN shops s ON s.id = i.shop_id AND s.tenant_id = i.tenant_id
                WHERE i.id = ? AND i.tenant_id = ?
                """, (rs, row) -> mapImport(rs), importId, tenantId);
        if (imports.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory import not found");
        }
        if (actor.tenantId() != null && !actor.roles().contains("ADMIN")
                && !actor.roles().contains("SUPERADMIN")) {
            requireAssignedShop(actor, imports.getFirst().shopId());
        }
        List<ImportItemView> items = jdbc.query("""
                SELECT ii.spreadsheet_row, ii.product_name, ii.barcode, ii.batch_number, ii.quantity,
                       ib.expiry_date
                FROM inventory_import_items ii
                JOIN inventory_batches ib ON ib.id = ii.batch_id
                WHERE ii.import_id = ? AND ii.tenant_id = ?
                ORDER BY ii.spreadsheet_row
                """, (rs, row) -> new ImportItemView(
                rs.getInt("spreadsheet_row"), rs.getString("product_name"), rs.getString("barcode"),
                rs.getString("batch_number"), rs.getInt("quantity"),
                rs.getObject("expiry_date", LocalDate.class)), importId, tenantId);
        return new ImportDetail(imports.getFirst(), items);
    }

    public byte[] template() {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Inventory");
            Row header = sheet.createRow(0);
            for (int column = 0; column < ALL_HEADERS.size(); column++) {
                header.createCell(column).setCellValue(ALL_HEADERS.get(column));
                sheet.setColumnWidth(column, Math.min(ALL_HEADERS.get(column).length() + 8, 24) * 256);
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0, 0, 0, ALL_HEADERS.size() - 1));
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not generate the inventory import template", exception);
        }
    }

    private List<ImportRow> parse(MultipartFile file) {
        try (InputStream input = file.getInputStream(); Workbook workbook = new XSSFWorkbook(input)) {
            if (workbook.getNumberOfSheets() == 0) {
                throw badRequest("The workbook has no worksheets");
            }
            Sheet sheet = workbook.getSheetAt(0);
            Row header = sheet.getRow(0);
            if (header == null) throw badRequest("The first worksheet must contain a header row");
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            var evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            Map<String, Integer> columns = new HashMap<>();
            Map<String, String> sourceHeaders = new HashMap<>();
            Set<String> seenHeaders = new HashSet<>();
            for (Cell cell : header) {
                String rawName = formatter.formatCellValue(cell, evaluator).trim();
                if (rawName.isEmpty()) continue;
                String headerKey = headerKey(rawName);
                if (!seenHeaders.add(headerKey)) {
                    throw badRequest("Duplicate column header: " + rawName);
                }
                String name = canonicalHeader(rawName);
                if (name == null) continue;
                String previousHeader = sourceHeaders.get(name);
                if (previousHeader == null || name.equals("selling_price")
                        && isPriceAfterGstHeader(rawName)) {
                    columns.put(name, cell.getColumnIndex());
                    sourceHeaders.put(name, rawName);
                } else if (!name.equals("selling_price")
                        || !isPriceAfterGstHeader(previousHeader)) {
                    throw badRequest("Multiple columns map to " + name
                            + "; keep only one, except Sell Price and Price after GST");
                }
            }
            List<String> missing = REQUIRED_HEADERS.stream().filter(name -> !columns.containsKey(name)).toList();
            if (!missing.isEmpty()) throw badRequest("Missing required columns: " + String.join(", ", missing));

            List<ImportRow> rows = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            int dataRowCount = 0;
            for (int index = 1; index <= sheet.getLastRowNum(); index++) {
                Row excelRow = sheet.getRow(index);
                if (excelRow == null || isEmpty(excelRow, formatter, evaluator)) continue;
                dataRowCount++;
                if (dataRowCount > MAX_ROWS) {
                    throw badRequest("A workbook may contain at most " + MAX_ROWS + " data rows");
                }
                try {
                    rows.add(parseRow(excelRow, index + 1, columns, formatter, evaluator));
                } catch (IllegalArgumentException exception) {
                    if (errors.size() < 20) errors.add("Row " + (index + 1) + ": " + exception.getMessage());
                }
            }
            if (!errors.isEmpty()) {
                String suffix = errors.size() == 20 ? " (showing the first 20 errors)" : "";
                throw badRequest(String.join("; ", errors) + suffix);
            }
            if (rows.isEmpty()) throw badRequest("The workbook contains no inventory rows");
            return rows;
        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof IllegalArgumentException) {
                throw badRequest("The uploaded file is not a valid .xlsx workbook");
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The uploaded file could not be read as an .xlsx workbook", exception);
        }
    }

    private ImportRow parseRow(Row row, int rowNumber, Map<String, Integer> columns,
                               DataFormatter formatter,
                               org.apache.poi.ss.usermodel.FormulaEvaluator evaluator) {
        String productName = text(row, columns, "product_name", formatter, evaluator);
        String batchNumber = text(row, columns, "batch_number", formatter, evaluator);
        if (productName.isBlank()) throw new IllegalArgumentException("product_name is required");
        if (batchNumber.isBlank()) throw new IllegalArgumentException("batch_number is required");
        String barcode = optionalText(row, columns, "barcode", formatter, evaluator);
        String genericName = optionalText(row, columns, "generic_name", formatter, evaluator);
        String strength = optionalText(row, columns, "strength", formatter, evaluator);
        String dosageForm = optionalText(row, columns, "dosage_form", formatter, evaluator);
        String packSize = optionalText(row, columns, "pack_size", formatter, evaluator);
        String hsnCode = optionalText(row, columns, "hsn_code", formatter, evaluator);
        BigDecimal gst = decimal(row, columns, "gst_percent", formatter, evaluator);
        BigDecimal purchase = decimal(row, columns, "purchase_price", formatter, evaluator);
        BigDecimal selling = decimal(row, columns, "selling_price", formatter, evaluator);
        BigDecimal mrp = decimal(row, columns, "mrp", formatter, evaluator);
        int quantity = integer(row, columns, "quantity", formatter, evaluator);
        LocalDate expiry = date(row, columns, "expiry_date", formatter, evaluator);
        LocalDate manufacturing = optionalDate(row, columns, "manufacturing_date", formatter, evaluator);
        boolean prescription = optionalBoolean(row, columns, "prescription_required", formatter, evaluator);
        requireTextLength("product_name", productName, 220);
        requireTextLength("barcode", barcode, 100);
        requireTextLength("generic_name", genericName, 220);
        requireTextLength("strength", strength, 80);
        requireTextLength("dosage_form", dosageForm, 80);
        requireTextLength("pack_size", packSize, 80);
        requireTextLength("hsn_code", hsnCode, 20);
        String normalizedDosageForm = emptyToNull(dosageForm);
        String normalizedPackSize = emptyToNull(packSize);
        try {
            MedicineUnits.unitsPerPack(normalizedDosageForm, normalizedPackSize);
        } catch (IllegalArgumentException exception) {
            throw badRequest(exception.getMessage());
        }
        requireTextLength("batch_number", batchNumber, 100);
        if (gst.signum() < 0 || gst.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException("gst_percent must be between 0 and 100");
        }
        requireMoneyScale("gst_percent", gst);
        if (purchase.signum() <= 0 || selling.signum() <= 0 || mrp.signum() <= 0) {
            throw new IllegalArgumentException("prices must be greater than zero");
        }
        requireMoneyScale("purchase_price", purchase);
        requireMoneyScale("selling_price", selling);
        requireMoneyScale("mrp", mrp);
        if (mrp.compareTo(selling) < 0) throw new IllegalArgumentException("mrp must be at least selling_price");
        if (quantity <= 0) throw new IllegalArgumentException("quantity must be a positive whole number");
        if (expiry.isBefore(LocalDate.now())) throw new IllegalArgumentException("expiry_date cannot be in the past");
        if (manufacturing != null && manufacturing.isAfter(expiry)) {
            throw new IllegalArgumentException("manufacturing_date must not be after expiry_date");
        }
        return new ImportRow(rowNumber, productName, emptyToNull(barcode), emptyToNull(genericName),
                emptyToNull(strength), normalizedDosageForm, normalizedPackSize, emptyToNull(hsnCode),
                gst, prescription, batchNumber, manufacturing, expiry, purchase, selling, mrp, quantity);
    }

    private Product findOrCreateProduct(UUID tenantId, ImportRow row) {
        if (row.barcode() != null) {
            List<Product> products = jdbc.query("""
                    SELECT m.id, m.name, b.barcode, m.units_per_pack
                    FROM medicine_barcodes b
                    JOIN medicines m ON m.id = b.medicine_id AND m.tenant_id = b.tenant_id
                    WHERE b.tenant_id = ? AND b.barcode = ? AND m.active = true
                    """, (rs, index) -> new Product(rs.getObject("id", UUID.class),
                    rs.getString("name"), rs.getString("barcode"), rs.getInt("units_per_pack"), false),
                    tenantId, row.barcode());
            if (!products.isEmpty()) return ensureBarcode(tenantId, products.getFirst());
        } else {
            List<Product> products = jdbc.query("""
                    SELECT m.id, m.name, b.barcode, m.units_per_pack
                    FROM medicines m
                    LEFT JOIN LATERAL (
                        SELECT barcode FROM medicine_barcodes
                        WHERE medicine_id = m.id AND tenant_id = m.tenant_id
                        ORDER BY id LIMIT 1
                    ) b ON true
                    WHERE m.tenant_id = ? AND m.active = true
                      AND lower(m.name) = lower(?)
                      AND COALESCE(lower(m.strength), '') = lower(COALESCE(?, ''))
                      AND COALESCE(lower(m.dosage_form), '') = lower(COALESCE(?, ''))
                      AND COALESCE(lower(m.pack_size), '') = lower(COALESCE(?, ''))
                    ORDER BY m.id LIMIT 1
                    """, (rs, index) -> new Product(rs.getObject("id", UUID.class),
                    rs.getString("name"), rs.getString("barcode"), rs.getInt("units_per_pack"), false),
                    tenantId, row.productName(),
                    row.strength(), row.dosageForm(), row.packSize());
            if (!products.isEmpty()) return ensureBarcode(tenantId, products.getFirst());
        }

        UUID medicineId = UUID.randomUUID();
        String barcode = row.barcode() == null ? internalBarcode() : row.barcode();
        jdbc.update("""
                INSERT INTO medicines(
                    id, tenant_id, name, generic_name, strength, dosage_form, pack_size,
                    hsn_code, gst_percent, prescription_required, units_per_pack
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, medicineId, tenantId, row.productName(), row.genericName(), row.strength(),
                row.dosageForm(), row.packSize(), row.hsnCode(), row.gstPercent(), row.prescriptionRequired(),
                inferUnitsPerPack(row.dosageForm(), row.packSize()));
        jdbc.update("""
                INSERT INTO medicine_barcodes(id, tenant_id, medicine_id, barcode, barcode_type)
                VALUES (?, ?, ?, ?, ?)
                """, UUID.randomUUID(), tenantId, medicineId, barcode,
                row.barcode() == null ? "CODE128" : "EXTERNAL");
        return new Product(medicineId, row.productName(), barcode,
                inferUnitsPerPack(row.dosageForm(), row.packSize()), true);
    }

    private UUID tenantForShop(UserPrincipal actor, UUID shopId) {
        List<UUID> tenantIds = jdbc.query("SELECT tenant_id FROM shops WHERE id = ?",
                (rs, row) -> rs.getObject(1, UUID.class), shopId);
        if (tenantIds.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        UUID tenantId = tenantIds.getFirst();
        if (!actor.roles().contains("SUPERADMIN") && !tenantId.equals(actor.tenantId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        }
        return tenantId;
    }

    private Product ensureBarcode(UUID tenantId, Product product) {
        if (product.barcode() != null && !product.barcode().isBlank()) return product;
        String barcode = internalBarcode();
        jdbc.update("""
                INSERT INTO medicine_barcodes(id, tenant_id, medicine_id, barcode, barcode_type)
                VALUES (?, ?, ?, ?, 'CODE128')
                """, UUID.randomUUID(), tenantId, product.id(), barcode);
        return new Product(product.id(), product.name(), barcode, product.unitsPerPack(), false);
    }

    private static int multiplyQuantity(int quantity, int unitsPerPack) {
        try {
            return Math.multiplyExact(quantity, unitsPerPack);
        } catch (ArithmeticException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Received quantity exceeds the supported inventory limit");
        }
    }

    private static int inferUnitsPerPack(String dosageForm, String packSize) {
        try {
            return MedicineUnits.unitsPerPack(dosageForm, packSize);
        } catch (IllegalArgumentException exception) {
            throw badRequest(exception.getMessage());
        }
    }

    private void requireShopBelongsToTenant(UUID tenantId, UUID shopId) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM shops WHERE id = ? AND tenant_id = ?",
                Integer.class, shopId, tenantId);
        if (count == null || count != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        }
    }

    private void requireAssignedShop(UserPrincipal actor, UUID shopId) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM user_shop_access WHERE user_id = ? AND shop_id = ?
                """, Integer.class, actor.id(), shopId);
        if (count == null || count != 1) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not assigned to this shop");
        }
    }

    private ImportView get(UUID importId, UUID tenantId) {
        return jdbc.queryForObject("""
                SELECT i.id, i.shop_id, s.name AS shop_name, i.original_filename, i.row_count,
                       i.products_created, i.batches_created, i.units_received, i.imported_by,
                       i.imported_by_name, i.created_at
                FROM inventory_imports i
                JOIN shops s ON s.id = i.shop_id AND s.tenant_id = i.tenant_id
                WHERE i.id = ? AND i.tenant_id = ?
                """, (rs, row) -> mapImport(rs), importId, tenantId);
    }

    private static ImportView mapImport(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ImportView(rs.getObject("id", UUID.class), rs.getObject("shop_id", UUID.class),
                rs.getString("shop_name"), rs.getString("original_filename"), rs.getInt("row_count"),
                rs.getInt("products_created"), rs.getInt("batches_created"), rs.getLong("units_received"),
                rs.getObject("imported_by", UUID.class), rs.getString("imported_by_name"),
                rs.getTimestamp("created_at").toInstant());
    }

    private static boolean isEmpty(Row row, DataFormatter formatter,
                                   org.apache.poi.ss.usermodel.FormulaEvaluator evaluator) {
        for (Cell cell : row) {
            if (!formatter.formatCellValue(cell, evaluator).isBlank()) return false;
        }
        return true;
    }

    private static String text(Row row, Map<String, Integer> columns, String column,
                               DataFormatter formatter,
                               org.apache.poi.ss.usermodel.FormulaEvaluator evaluator) {
        Integer index = columns.get(column);
        if (index == null) return "";
        Cell cell = row.getCell(index);
        return cell == null ? "" : formatter.formatCellValue(cell, evaluator).trim();
    }

    private static String optionalText(Row row, Map<String, Integer> columns, String column,
                                       DataFormatter formatter,
                                       org.apache.poi.ss.usermodel.FormulaEvaluator evaluator) {
        return text(row, columns, column, formatter, evaluator);
    }

    private static BigDecimal decimal(Row row, Map<String, Integer> columns, String column,
                                      DataFormatter formatter,
                                      org.apache.poi.ss.usermodel.FormulaEvaluator evaluator) {
        String value = text(row, columns, column, formatter, evaluator).replace(",", "");
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(column + " must be a valid number");
        }
    }

    private static int integer(Row row, Map<String, Integer> columns, String column,
                               DataFormatter formatter,
                               org.apache.poi.ss.usermodel.FormulaEvaluator evaluator) {
        try {
            return new BigDecimal(text(row, columns, column, formatter, evaluator).replace(",", ""))
                    .intValueExact();
        } catch (ArithmeticException | NumberFormatException exception) {
            throw new IllegalArgumentException(column + " must be a whole number");
        }
    }

    private static LocalDate date(Row row, Map<String, Integer> columns, String column,
                                  DataFormatter formatter,
                                  org.apache.poi.ss.usermodel.FormulaEvaluator evaluator) {
        Integer index = columns.get(column);
        Cell cell = index == null ? null : row.getCell(index);
        if (cell != null && cell.getCellType() == org.apache.poi.ss.usermodel.CellType.NUMERIC
                && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate();
        }
        try {
            String value = text(row, columns, column, formatter, evaluator);
            try {
                return LocalDate.parse(value);
            } catch (DateTimeParseException ignored) {
                return LocalDate.parse(value, DateTimeFormatter.ofPattern("dd-MM-uuuu", Locale.ROOT));
            }
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException(column + " must be an Excel date, YYYY-MM-DD, or DD-MM-YYYY");
        }
    }

    static String canonicalHeader(String rawHeader) {
        return switch (headerKey(rawHeader)) {
            case "productname", "medicinename" -> "product_name";
            case "batchnumber", "batchno" -> "batch_number";
            case "expirydate" -> "expiry_date";
            case "purchaseprice", "buyingprice", "buyprice" -> "purchase_price";
            case "sellingprice", "sellprice", "priceaftergst" -> "selling_price";
            case "gst", "gstpercent" -> "gst_percent";
            case "mrp" -> "mrp";
            case "quantity", "qty" -> "quantity";
            case "packsize" -> "pack_size";
            case "serialno", "sno" -> "serial_no";
            case "barcode" -> "barcode";
            case "genericname" -> "generic_name";
            case "strength" -> "strength";
            case "dosageform" -> "dosage_form";
            case "hscode", "hsncode" -> "hsn_code";
            case "prescriptionrequired" -> "prescription_required";
            case "manufacturingdate" -> "manufacturing_date";
            default -> null;
        };
    }

    private static String headerKey(String rawHeader) {
        return rawHeader.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static boolean isPriceAfterGstHeader(String rawHeader) {
        return headerKey(rawHeader).equals("priceaftergst");
    }

    private static LocalDate optionalDate(Row row, Map<String, Integer> columns, String column,
                                          DataFormatter formatter,
                                          org.apache.poi.ss.usermodel.FormulaEvaluator evaluator) {
        String value = text(row, columns, column, formatter, evaluator);
        if (value.isBlank()) return null;
        return date(row, columns, column, formatter, evaluator);
    }

    private static boolean optionalBoolean(Row row, Map<String, Integer> columns, String column,
                                           DataFormatter formatter,
                                           org.apache.poi.ss.usermodel.FormulaEvaluator evaluator) {
        String value = text(row, columns, column, formatter, evaluator).toLowerCase(Locale.ROOT);
        if (value.isBlank() || value.equals("false") || value.equals("no") || value.equals("0")) return false;
        if (value.equals("true") || value.equals("yes") || value.equals("1")) return true;
        throw new IllegalArgumentException(column + " must be true or false");
    }

    private static String safeFilename(String filename) {
        if (filename == null || filename.isBlank()) return "inventory.xlsx";
        String sanitized = filename.replace('\\', '/');
        sanitized = sanitized.substring(sanitized.lastIndexOf('/') + 1).trim();
        if (sanitized.isBlank() || sanitized.length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid uploaded filename");
        }
        return sanitized;
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static void requireTextLength(String name, String value, int maxLength) {
        if (value != null && value.length() > maxLength) {
            throw new IllegalArgumentException(name + " must be at most " + maxLength + " characters");
        }
    }

    private static void requireMoneyScale(String name, BigDecimal value) {
        if (value.stripTrailingZeros().scale() > 2 || value.precision() - value.scale() > 10) {
            throw new IllegalArgumentException(name + " supports at most 10 integer digits and 2 decimals");
        }
    }

    private static String internalBarcode() {
        return "MS" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private record Product(UUID id, String name, String barcode, int unitsPerPack, boolean created) {}
    private record ImportRow(int spreadsheetRow, String productName, String barcode, String genericName,
                             String strength, String dosageForm, String packSize, String hsnCode,
                             BigDecimal gstPercent, boolean prescriptionRequired, String batchNumber,
                             LocalDate manufacturingDate, LocalDate expiryDate, BigDecimal purchasePrice,
                             BigDecimal sellingPrice, BigDecimal mrp, int quantity) {}

    public record ImportView(UUID id, UUID shopId, String shopName, String filename, int rowCount,
                             int productsCreated, int batchesCreated, long unitsReceived,
                             UUID importedBy, String importedByName, Instant createdAt) {}
    public record ImportItemView(int spreadsheetRow, String productName, String barcode,
                                 String batchNumber, int quantity, LocalDate expiryDate) {}
    public record ImportDetail(ImportView upload, List<ImportItemView> items) {}
}
