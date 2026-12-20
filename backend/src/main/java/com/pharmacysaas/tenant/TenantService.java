package com.pharmacysaas.tenant;

import com.pharmacysaas.auth.AuthService;
import com.pharmacysaas.security.UserPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class TenantService {
    private static final Set<String> TENANT_ROLES = Set.of("ADMIN", "SHOP_ADMIN", "PHARMACIST");

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;

    public TenantService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public TenantView create(TenantRequest request) {
        UUID tenantId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        jdbc.update("INSERT INTO tenants(id, name, legal_name, gstin) VALUES (?, ?, ?, ?)",
                tenantId, request.name().trim(), blankToNull(request.legalName()), blankToNull(request.gstin()));
        jdbc.update("""
                INSERT INTO app_users(id, tenant_id, email, password_hash, full_name)
                VALUES (?, ?, ?, ?, ?)
                """, adminId, tenantId, request.adminEmail().trim().toLowerCase(),
                passwordEncoder.encode(request.adminPassword()), request.adminName().trim());
        jdbc.update("""
                INSERT INTO user_roles(user_id, role_id)
                SELECT ?, id FROM roles WHERE code = 'ADMIN'
                """, adminId);
        return new TenantView(tenantId, request.name().trim(), blankToNull(request.legalName()),
                blankToNull(request.gstin()), request.adminEmail().trim().toLowerCase(), 1);
    }

    public List<TenantView> list() {
        return jdbc.query("""
                SELECT t.id, t.name, t.legal_name, t.gstin, count(u.id) AS user_count
                FROM tenants t LEFT JOIN app_users u ON u.tenant_id = t.id
                GROUP BY t.id ORDER BY t.created_at DESC
                """, (rs, row) -> new TenantView(rs.getObject("id", UUID.class), rs.getString("name"),
                rs.getString("legal_name"), rs.getString("gstin"), null, rs.getInt("user_count")));
    }

    @Transactional
    public AuthService.UserView createUser(UserPrincipal actor, UserRequest request) {
        Set<String> roles = normalizeRoles(request.roles());
        Set<UUID> shopIds = validateShopIds(actor.tenantId(), roles, request.shopIds());
        UUID userId = UUID.randomUUID();
        String email = request.email().trim().toLowerCase();
        jdbc.update("""
                INSERT INTO app_users(id, tenant_id, email, password_hash, full_name)
                VALUES (?, ?, ?, ?, ?)
                """, userId, actor.tenantId(), email, passwordEncoder.encode(request.password()), request.name().trim());
        assignRoles(userId, roles);
        assignShops(userId, shopIds);
        return new AuthService.UserView(userId, email, request.name().trim(), actor.tenantId(),
                tenantName(actor.tenantId()), roles, shopIds);
    }

    @Transactional
    public AuthService.UserView updateUser(UserPrincipal actor, UUID userId, UserUpdateRequest request) {
        Set<String> roles = normalizeRoles(request.roles());
        Set<UUID> shopIds = validateShopIds(actor.tenantId(), roles, request.shopIds());
        AuthService.UserView existing = findActiveTenantUser(actor, userId);
        if (actor.id().equals(userId) && !roles.contains("ADMIN")) {
            throw new IllegalArgumentException("You cannot remove your own ADMIN role");
        }
        if (existing.roles().contains("ADMIN") && !roles.contains("ADMIN") && activeAdminCount(actor) <= 1) {
            throw new IllegalArgumentException("The tenant must have at least one active ADMIN");
        }

        String email = request.email().trim().toLowerCase();
        jdbc.update("UPDATE app_users SET email = ?, full_name = ? WHERE id = ? AND tenant_id = ? AND active = true",
                email, request.name().trim(), userId, actor.tenantId());
        jdbc.update("DELETE FROM user_roles WHERE user_id = ?", userId);
        assignRoles(userId, roles);
        jdbc.update("DELETE FROM user_shop_access WHERE user_id = ?", userId);
        assignShops(userId, shopIds);
        return new AuthService.UserView(userId, email, request.name().trim(), actor.tenantId(),
                tenantName(actor.tenantId()), roles, shopIds);
    }

    @Transactional
    public void deleteUser(UserPrincipal actor, UUID userId) {
        AuthService.UserView existing = findActiveTenantUser(actor, userId);
        if (actor.id().equals(userId)) {
            throw new IllegalArgumentException("You cannot delete your own account");
        }
        if (existing.roles().contains("ADMIN") && activeAdminCount(actor) <= 1) {
            throw new IllegalArgumentException("The tenant must have at least one active ADMIN");
        }
        jdbc.update("DELETE FROM user_shop_access WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM user_roles WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM app_users WHERE id = ? AND tenant_id = ?", userId, actor.tenantId());
    }

    public List<AuthService.UserView> listUsers(UserPrincipal actor) {
        return jdbc.query("""
                SELECT u.id, u.email, u.full_name, t.name AS tenant_name,
                       string_agg(r.code, ',' ORDER BY r.code) AS role_codes
                FROM app_users u
                JOIN tenants t ON t.id = u.tenant_id
                LEFT JOIN user_roles ur ON ur.user_id = u.id
                LEFT JOIN roles r ON r.id = ur.role_id
                WHERE u.tenant_id = ? AND u.active = true
                GROUP BY u.id, t.name ORDER BY u.created_at DESC
                """, (rs, row) -> new AuthService.UserView(rs.getObject("id", UUID.class), rs.getString("email"),
                rs.getString("full_name"), actor.tenantId(), rs.getString("tenant_name"),
                rs.getString("role_codes") == null ? Set.of() : Set.of(rs.getString("role_codes").split(",")),
                shopIds(rs.getObject("id", UUID.class))),
                actor.tenantId());
    }

    private AuthService.UserView findActiveTenantUser(UserPrincipal actor, UUID userId) {
        List<AuthService.UserView> users = jdbc.query("""
                SELECT u.id, u.email, u.full_name, t.name AS tenant_name,
                       string_agg(r.code, ',' ORDER BY r.code) AS role_codes
                FROM app_users u
                JOIN tenants t ON t.id = u.tenant_id
                LEFT JOIN user_roles ur ON ur.user_id = u.id
                LEFT JOIN roles r ON r.id = ur.role_id
                WHERE u.id = ? AND u.tenant_id = ? AND u.active = true
                GROUP BY u.id, t.name
                """, (rs, row) -> new AuthService.UserView(rs.getObject("id", UUID.class), rs.getString("email"),
                rs.getString("full_name"), actor.tenantId(), rs.getString("tenant_name"),
                rs.getString("role_codes") == null ? Set.of() : Set.of(rs.getString("role_codes").split(",")),
                shopIds(rs.getObject("id", UUID.class))),
                userId, actor.tenantId());
        if (users.isEmpty()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "User not found in your tenant");
        }
        return users.getFirst();
    }

    private int activeAdminCount(UserPrincipal actor) {
        return jdbc.queryForObject("""
                SELECT count(DISTINCT u.id)
                FROM app_users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                WHERE u.tenant_id = ? AND u.active = true AND r.code = 'ADMIN'
                """, Integer.class, actor.tenantId());
    }

    private Set<UUID> validateShopIds(UUID tenantId, Set<String> roles, List<UUID> requestedShopIds) {
        Set<UUID> shopIds = requestedShopIds == null
                ? Set.of()
                : requestedShopIds.stream().filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (!roles.contains("ADMIN") && shopIds.isEmpty()) {
            throw new IllegalArgumentException("Assign at least one shop to a Shop Admin or Pharmacist");
        }
        for (UUID shopId : shopIds) {
            Integer count = jdbc.queryForObject(
                    "SELECT count(*) FROM shops WHERE id = ? AND tenant_id = ?", Integer.class, shopId, tenantId);
            if (count == null || count != 1) {
                throw new IllegalArgumentException("Shop assignments must belong to your tenant");
            }
        }
        return shopIds;
    }

    private void assignShops(UUID userId, Set<UUID> shopIds) {
        for (UUID shopId : shopIds) {
            jdbc.update("INSERT INTO user_shop_access(user_id, shop_id) VALUES (?, ?)", userId, shopId);
        }
    }

    private Set<UUID> shopIds(UUID userId) {
        return Set.copyOf(jdbc.queryForList(
                "SELECT shop_id FROM user_shop_access WHERE user_id = ?", UUID.class, userId));
    }

    private Set<String> normalizeRoles(List<String> requestedRoles) {
        if (requestedRoles == null || requestedRoles.isEmpty()) {
            throw new IllegalArgumentException("Assign at least one role");
        }
        Set<String> roles = requestedRoles.stream()
                .map(role -> role == null ? "" : role.trim().toUpperCase())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (roles.contains("")) {
            throw new IllegalArgumentException("Roles cannot be blank");
        }
        Set<String> invalidRoles = new java.util.HashSet<>(roles);
        invalidRoles.removeAll(TENANT_ROLES);
        if (!invalidRoles.isEmpty()) {
            throw new IllegalArgumentException("Roles must be selected from " + TENANT_ROLES);
        }
        return roles;
    }

    private void assignRoles(UUID userId, Set<String> roles) {
        for (String role : roles) {
            int assigned = jdbc.update("""
                    INSERT INTO user_roles(user_id, role_id)
                    SELECT ?, id FROM roles WHERE code = ?
                    """, userId, role);
            if (assigned != 1) throw new IllegalStateException("Configured tenant role was not found: " + role);
        }
    }

    private String tenantName(UUID tenantId) {
        return jdbc.queryForObject("SELECT name FROM tenants WHERE id = ?", String.class, tenantId);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record TenantRequest(String name, String legalName, String gstin, String adminName,
                                String adminEmail, String adminPassword) {}
    public record TenantView(UUID id, String name, String legalName, String gstin, String adminEmail,
                             int userCount) {}
    public record UserRequest(String name, String email, String password, List<String> roles, List<UUID> shopIds) {}
    public record UserUpdateRequest(String name, String email, List<String> roles, List<UUID> shopIds) {}
}
