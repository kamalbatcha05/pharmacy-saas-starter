package com.pharmacysaas.tenant;

import com.pharmacysaas.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspace")
@Tag(name = "Workspace and reports", description = "Tenant dashboard, subscription summary, and inventory insights.")
@SecurityRequirement(name = "bearerAuth")
public class WorkspaceController {
    private final WorkspaceService workspaceService;

    public WorkspaceController(WorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
    }

    @GetMapping
    @Operation(summary = "Get workspace dashboard", description = "Tenant admins receive their own tenant workspace. Super Admins must provide tenantId to view a tenant's workspace.")
    public WorkspaceService.WorkspaceView getWorkspace(
            @AuthenticationPrincipal UserPrincipal principal,
            @Parameter(description = "Required for SUPERADMIN; must be omitted by tenant users.")
            @RequestParam(required = false) UUID tenantId) {
        return workspaceService.load(principal, tenantId);
    }
}
