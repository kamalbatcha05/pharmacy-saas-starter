package com.pharmacysaas.tenant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tenants")
@Tag(name = "Tenants", description = "Super Admin tenant provisioning and management.")
@SecurityRequirement(name = "bearerAuth")
public class TenantController {
    private final TenantService tenantService;

    public TenantController(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    @GetMapping
    @Operation(summary = "List tenants", description = "Lists all tenant organizations. Requires the SUPERADMIN role.")
    public List<TenantService.TenantView> listTenants() {
        return tenantService.list();
    }

    @PostMapping
    @Operation(summary = "Create tenant", description = "Creates a tenant and its initial ADMIN account. Requires the SUPERADMIN role.")
    public TenantService.TenantView createTenant(@Valid @RequestBody CreateTenantRequest request) {
        return tenantService.create(new TenantService.TenantRequest(request.name(), request.legalName(),
                request.gstin(), request.adminName(), request.adminEmail(), request.adminPassword()));
    }

    public record CreateTenantRequest(@NotBlank @Size(max = 160) String name,
                                      @Size(max = 200) String legalName,
                                      @Size(max = 15) String gstin,
                                      @NotBlank @Size(max = 160) String adminName,
                                      @NotBlank @Email @Size(max = 190) String adminEmail,
                                      @NotBlank @Size(min = 12) String adminPassword) {}
}
