package com.pharmacysaas.tenant;

import com.pharmacysaas.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shops")
@Tag(name = "Shops and subscriptions", description = "Tenant shop creation and Super Admin subscription management.")
@SecurityRequirement(name = "bearerAuth")
public class ShopController {
    private final JdbcTemplate jdbc;

    public ShopController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostMapping
    @Operation(summary = "Create shop", description = "Creates a shop for the authenticated tenant. New shops have no subscription and remain locked until a Super Admin assigns one. Requires the ADMIN role.")
    public WorkspaceService.ShopView createShop(@AuthenticationPrincipal UserPrincipal principal,
                                                 @Valid @RequestBody CreateShopRequest request) {
        if (!principal.roles().contains("ADMIN") || principal.tenantId() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tenant administrators can create shops");
        }
        UUID shopId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO shops(id, tenant_id, name, code, address, upi_vpa)
                VALUES (?, ?, ?, ?, ?, ?)
                """, shopId, principal.tenantId(), request.name().trim(), request.code().trim().toUpperCase(),
                blankToNull(request.address()), blankToNull(request.upiVpa()));
        return new WorkspaceService.ShopView(shopId, request.name().trim(), request.code().trim().toUpperCase(),
                blankToNull(request.address()), blankToNull(request.upiVpa()), null, null, null, "UNSUBSCRIBED");
    }

    @PutMapping("/{shopId}/payment-settings")
    @Operation(summary = "Update shop UPI settings", description = "Sets the shop's UPI VPA used to generate payment QR intents. Requires the tenant ADMIN role.")
    public WorkspaceService.ShopView updatePaymentSettings(@AuthenticationPrincipal UserPrincipal principal,
                                                            @PathVariable UUID shopId,
                                                            @Valid @RequestBody PaymentSettingsRequest request) {
        requireTenantAdmin(principal);
        int updated = jdbc.update("""
                UPDATE shops SET upi_vpa = ?
                WHERE id = ? AND tenant_id = ?
                """, blankToNull(request.upiVpa()), shopId, principal.tenantId());
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        }
        return jdbc.queryForObject("""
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
                WHERE s.id = ? AND s.tenant_id = ?
                """, (rs, row) -> new WorkspaceService.ShopView(rs.getObject("id", UUID.class),
                rs.getString("name"), rs.getString("code"), rs.getString("address"), rs.getString("upi_vpa"),
                rs.getString("plan_name"), rs.getObject("starts_on", LocalDate.class),
                rs.getObject("expires_on", LocalDate.class), rs.getString("subscription_status")),
                shopId, principal.tenantId());
    }

    @PutMapping("/{shopId}/subscription")
    @Operation(summary = "Assign or update subscription", description = "Assigns or renews this shop's subscription and can manually lock it. Expired and future-start subscriptions are locked automatically. Requires the SUPERADMIN role.")
    public WorkspaceService.ShopView setSubscription(@AuthenticationPrincipal UserPrincipal principal,
                                                       @PathVariable UUID shopId,
                                                       @Valid @RequestBody SubscriptionRequest request) {
        if (!principal.roles().contains("SUPERADMIN")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Super Admin can manage subscriptions");
        }
        if (request.expiresOn().isBefore(request.startsOn())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expiry date must be on or after start date");
        }
        var shops = jdbc.query("""
                SELECT s.id, s.name, s.code, s.address, s.upi_vpa
                FROM shops s WHERE s.id = ?
                """, (rs, row) -> new WorkspaceService.ShopView(rs.getObject("id", UUID.class),
                rs.getString("name"), rs.getString("code"), rs.getString("address"),
                rs.getString("upi_vpa"), request.planName().trim(), request.startsOn(), request.expiresOn(),
                "ACTIVE"), shopId);
        if (shops.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        }
        jdbc.update("""
                INSERT INTO shop_subscriptions(id, shop_id, plan_name, starts_on, expires_on, manually_locked, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, now())
                ON CONFLICT (shop_id) DO UPDATE SET plan_name = EXCLUDED.plan_name,
                    starts_on = EXCLUDED.starts_on, expires_on = EXCLUDED.expires_on,
                    manually_locked = EXCLUDED.manually_locked, updated_at = now()
                """, UUID.randomUUID(), shopId, request.planName().trim(), request.startsOn(),
                request.expiresOn(), request.locked());
        var shop = shops.getFirst();
        String status = request.locked() ? "LOCKED"
                : request.expiresOn().isBefore(LocalDate.now()) ? "EXPIRED"
                : request.startsOn().isAfter(LocalDate.now()) ? "PENDING" : "ACTIVE";
        return new WorkspaceService.ShopView(shop.id(), shop.name(), shop.code(), shop.address(), shop.upiVpa(),
                request.planName().trim(), request.startsOn(), request.expiresOn(), status);
    }

    public record CreateShopRequest(@NotBlank @Size(max = 160) String name,
                                    @NotBlank @Size(max = 40) String code,
                                    @Size(max = 2000) String address,
                                    @Pattern(regexp = "^[A-Za-z0-9._-]{2,100}@[A-Za-z0-9.-]{2,64}$",
                                            message = "UPI ID must look like name@bank")
                                    @Size(max = 165) String upiVpa) {}
    public record PaymentSettingsRequest(
            @Pattern(regexp = "^[A-Za-z0-9._-]{2,100}@[A-Za-z0-9.-]{2,64}$",
                    message = "UPI ID must look like name@bank")
            @Size(max = 165) String upiVpa) {}
    public record SubscriptionRequest(@NotBlank @Size(max = 100) String planName,
                                      @NotNull LocalDate startsOn,
                                      @NotNull LocalDate expiresOn,
                                      boolean locked) {}

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void requireTenantAdmin(UserPrincipal principal) {
        if (principal.tenantId() == null || !principal.roles().contains("ADMIN")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only a tenant administrator can update shop payment settings");
        }
    }
}
