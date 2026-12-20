package com.pharmacysaas.tenant;

import com.pharmacysaas.auth.AuthService;
import com.pharmacysaas.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users", description = "Manage users in the authenticated tenant.")
@SecurityRequirement(name = "bearerAuth")
public class UserController {
    private final TenantService tenantService;

    public UserController(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    @GetMapping
    @Operation(summary = "List tenant users", description = "Lists members of the authenticated tenant. Requires the ADMIN role.")
    public List<AuthService.UserView> listUsers(@AuthenticationPrincipal UserPrincipal principal) {
        return tenantService.listUsers(principal);
    }

    @PostMapping
    @Operation(summary = "Create tenant user", description = "Creates a user and assigns one or more tenant roles. Requires the ADMIN role.")
    public AuthService.UserView createUser(@AuthenticationPrincipal UserPrincipal principal,
                                           @Valid @RequestBody CreateUserRequest request) {
        return tenantService.createUser(principal,
                new TenantService.UserRequest(request.name(), request.email(), request.password(),
                        request.roles() == null || request.roles().isEmpty()
                                ? request.role() == null ? List.of() : List.of(request.role())
                                : request.roles(), request.shopIds()));
    }

    @PutMapping("/{userId}")
    @Operation(summary = "Edit tenant user", description = "Updates a user's name, email, and one or more roles. The tenant must retain at least one active ADMIN.")
    public AuthService.UserView updateUser(@AuthenticationPrincipal UserPrincipal principal,
                                           @PathVariable java.util.UUID userId,
                                           @Valid @RequestBody UpdateUserRequest request) {
        return tenantService.updateUser(principal, userId,
                new TenantService.UserUpdateRequest(request.name(), request.email(), request.roles(),
                        request.shopIds()));
    }

    @DeleteMapping("/{userId}")
    @Operation(summary = "Delete tenant user", description = "Permanently deletes a tenant user and their role/shop assignments. The tenant must retain at least one active ADMIN.")
    public ResponseEntity<Void> deleteUser(@AuthenticationPrincipal UserPrincipal principal,
                                           @PathVariable java.util.UUID userId) {
        tenantService.deleteUser(principal, userId);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    public record CreateUserRequest(@NotBlank @Size(max = 160) String name,
                                    @NotBlank @Email @Size(max = 190) String email,
                                    @NotBlank @Size(min = 12) String password,
                                    List<@NotBlank String> roles,
                                    String role,
                                    List<UUID> shopIds) {}
    public record UpdateUserRequest(@NotBlank @Size(max = 160) String name,
                                    @NotBlank @Email @Size(max = 190) String email,
                                    @jakarta.validation.constraints.NotEmpty List<@NotBlank String> roles,
                                    List<UUID> shopIds) {}
}
