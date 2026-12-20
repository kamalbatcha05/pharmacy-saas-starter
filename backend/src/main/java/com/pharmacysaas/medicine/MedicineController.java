package com.pharmacysaas.medicine;

import com.pharmacysaas.security.UserPrincipal;
import com.pharmacysaas.tenant.WorkspaceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/medicines")
@Tag(name = "Medicines", description = "Persistent tenant-scoped medicine catalog and barcode lookup.")
@SecurityRequirement(name = "bearerAuth")
public class MedicineController {
    private final MedicineService medicineService;

    public MedicineController(MedicineService medicineService) {
        this.medicineService = medicineService;
    }

    @PostMapping
    @Operation(summary = "Create medicine", description = "Creates a medicine in the authenticated tenant and generates an internal Code 128 barcode when one is not provided. Requires tenant ADMIN.")
    public MedicineService.MedicineView create(@AuthenticationPrincipal UserPrincipal principal,
                                                @Valid @RequestBody MedicineRequest request) {
        requireCatalogAdmin(principal);
        return medicineService.create(principal, request);
    }

    @GetMapping
    @Operation(summary = "List medicines", description = "Lists persistent medicines and their assigned product barcodes for the authenticated tenant.")
    public List<MedicineService.MedicineView> list(@AuthenticationPrincipal UserPrincipal principal,
                                                    @RequestParam(required = false) UUID tenantId) {
        return medicineService.list(principal, tenantId);
    }

    @GetMapping("/barcode/{barcode}")
    @Operation(summary = "Scan or look up product barcode", description = "Looks up a tenant-owned barcode and returns current eligible stock and FEFO selling price for the selected active shop.")
    public MedicineService.BarcodeLookup lookupBarcode(@AuthenticationPrincipal UserPrincipal principal,
                                                        @PathVariable @Size(max = 100) String barcode,
                                                        @RequestParam UUID shopId) {
        return medicineService.lookupBarcode(principal, barcode, shopId);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get medicine")
    public MedicineService.MedicineView get(@AuthenticationPrincipal UserPrincipal principal,
                                            @PathVariable UUID id) {
        return medicineService.get(principal, id);
    }

    private static void requireCatalogAdmin(UserPrincipal principal) {
        if (principal.tenantId() == null
                || !principal.roles().contains("ADMIN")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "A tenant ADMIN role is required to manage the medicine catalog");
        }
    }

    public record MedicineRequest(@NotBlank @Size(max = 220) String name,
                                  @Size(max = 220) String genericName,
                                  @Size(max = 80) String strength,
                                  @Size(max = 80) String dosageForm,
                                  @Size(max = 80) String packSize,
                                  @Size(max = 20) String hsnCode,
                                  @DecimalMin("0.0") BigDecimal gstPercent,
                                  boolean prescriptionRequired,
                                  @Size(max = 100) String barcode) {}
}
