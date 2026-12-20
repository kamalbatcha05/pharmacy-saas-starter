package com.pharmacysaas.inventory;

import com.pharmacysaas.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/v1/inventory/batches")
@Tag(name = "Inventory batches", description = "Persistent stock receiving and batch lookup. Shop access requires an active subscription.")
@SecurityRequirement(name = "bearerAuth")
public class InventoryController {
    private final InventoryService inventoryService;
    private final InventoryImportService inventoryImportService;

    public InventoryController(InventoryService inventoryService, InventoryImportService inventoryImportService) {
        this.inventoryService = inventoryService;
        this.inventoryImportService = inventoryImportService;
    }

    @PostMapping(value = "/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Import inventory from Excel", description = "Atomically imports a .xlsx workbook, creates missing products, receives inventory batches, and saves an import history. Requires tenant ADMIN.")
    public InventoryImportService.ImportView importWorkbook(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam UUID shopId,
            @RequestParam("file") MultipartFile file) {
        return inventoryImportService.importWorkbook(principal, shopId, file);
    }

    @GetMapping("/imports")
    @Operation(summary = "List inventory imports", description = "Lists successful inventory Excel uploads for the authenticated tenant or selected Super Admin tenant.")
    public List<InventoryImportService.ImportView> listImports(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) UUID tenantId,
            @RequestParam(required = false) UUID shopId) {
        return inventoryImportService.list(principal, tenantId, shopId);
    }

    @GetMapping("/imports/{importId}")
    @Operation(summary = "View an inventory import", description = "Returns the products and batches included in one successful Excel upload.")
    public InventoryImportService.ImportDetail getImport(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID importId,
            @RequestParam(required = false) UUID tenantId) {
        return inventoryImportService.get(principal, importId, tenantId);
    }

    @GetMapping("/imports/template")
    @Operation(summary = "Download inventory Excel template")
    public ResponseEntity<byte[]> downloadImportTemplate() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"inventory-import-template.xlsx\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(inventoryImportService.template());
    }

    @PostMapping
    @Operation(summary = "Receive inventory batch", description = "Records a stock receipt and stock movement for an active subscribed shop. Requires tenant ADMIN.")
    public InventoryService.BatchView receive(@AuthenticationPrincipal UserPrincipal principal,
                                              @Valid @RequestBody BatchRequest request) {
        requireInventoryAdmin(principal);
        return inventoryService.receive(principal, request);
    }

    @GetMapping
    @Operation(summary = "List inventory batches", description = "Lists persistent batches in the selected active shop, or all active shops the caller can access.")
    public List<InventoryService.BatchView> list(@AuthenticationPrincipal UserPrincipal principal,
                                                 @RequestParam(required = false) UUID shopId,
                                                 @RequestParam(required = false) UUID tenantId) {
        return inventoryService.list(principal, shopId, tenantId);
    }

    @GetMapping("/expiry")
    @Operation(summary = "List expiring batches", description = "Lists stocked batches expiring within the selected number of days.")
    public List<InventoryService.BatchView> expiring(@AuthenticationPrincipal UserPrincipal principal,
                                                     @RequestParam(defaultValue = "90") int withinDays,
                                                     @RequestParam(required = false) UUID shopId,
                                                     @RequestParam(required = false) UUID tenantId) {
        return inventoryService.expiring(principal, shopId, tenantId, withinDays);
    }

    private static void requireInventoryAdmin(UserPrincipal principal) {
        if (principal.tenantId() == null
                || !principal.roles().contains("ADMIN")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "A tenant ADMIN role is required to receive inventory");
        }
    }

    public record BatchRequest(@NotNull UUID shopId,
                               @NotNull UUID medicineId,
                               UUID supplierId,
                               @NotBlank @Size(max = 100) String batchNumber,
                               LocalDate manufacturingDate,
                               @NotNull LocalDate expiryDate,
                               @NotNull @DecimalMin(value = "0.0", inclusive = false) BigDecimal purchasePrice,
                               @NotNull @DecimalMin(value = "0.0", inclusive = false) BigDecimal sellingPrice,
                               @NotNull @DecimalMin(value = "0.0", inclusive = false) BigDecimal mrp,
                               @NotNull @DecimalMin("0.0") BigDecimal gstPercent,
                               @Min(1) int quantity) {}
}
