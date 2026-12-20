package com.pharmacysaas.auth;

import com.pharmacysaas.security.JwtService;
import com.pharmacysaas.security.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;
import java.util.UUID;

@Service
public class AuthService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public LoginResponse login(LoginRequest request) {
        String email = request.email().trim().toLowerCase();
        var systemAdmins = jdbc.query(
                "SELECT id, email, full_name, password_hash FROM system_admins WHERE lower(email) = ? AND active = true",
                (rs, row) -> new Account(rs.getObject("id", UUID.class), rs.getString("email"),
                        rs.getString("full_name"), rs.getString("password_hash"), null, Set.of("SUPERADMIN")),
                email);
        if (!systemAdmins.isEmpty()) {
            return createSession(systemAdmins.getFirst(), request.password());
        }

        String query = """
                SELECT u.id, u.email, u.full_name, u.password_hash, u.tenant_id
                FROM app_users u
                WHERE lower(u.email) = ? AND u.active = true
                """ + (request.tenantId() == null ? "" : " AND u.tenant_id = ?");
        var users = jdbc.query(query,
                (rs, row) -> new Account(rs.getObject("id", UUID.class), rs.getString("email"),
                        rs.getString("full_name"), rs.getString("password_hash"),
                        rs.getObject("tenant_id", UUID.class), rolesFor(rs.getObject("id", UUID.class))),
                request.tenantId() == null ? new Object[]{email} : new Object[]{email, request.tenantId()});

        if (users.size() > 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "This email belongs to multiple tenants; provide the tenant ID to sign in");
        }
        if (users.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        return createSession(users.getFirst(), request.password());
    }

    private Set<String> rolesFor(UUID userId) {
        return Set.copyOf(jdbc.queryForList(
                "SELECT r.code FROM roles r JOIN user_roles ur ON ur.role_id = r.id WHERE ur.user_id = ?",
                String.class, userId));
    }

    private LoginResponse createSession(Account account, String password) {
        if (!passwordEncoder.matches(password, account.passwordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        var principal = new UserPrincipal(account.id(), account.email(), account.tenantId(), account.roles());
        return new LoginResponse(jwtService.issue(principal),
                new UserView(account.id(), account.email(), account.name(), account.tenantId(),
                        account.tenantId() == null ? null : tenantName(account.tenantId()), account.roles(),
                        account.tenantId() == null ? Set.of() : shopIds(account.id())));
    }

    private Set<UUID> shopIds(UUID userId) {
        return Set.copyOf(jdbc.queryForList(
                "SELECT shop_id FROM user_shop_access WHERE user_id = ?", UUID.class, userId));
    }

    private String tenantName(UUID tenantId) {
        return jdbc.queryForObject("SELECT name FROM tenants WHERE id = ?", String.class, tenantId);
    }

    public record LoginRequest(String email, String password, UUID tenantId) {}
    public record LoginResponse(String accessToken, UserView user) {}
    public record UserView(UUID id, String email, String name, UUID tenantId, String tenantName,
                           Set<String> roles, Set<UUID> shopIds) {}
    private record Account(UUID id, String email, String name, String passwordHash, UUID tenantId, Set<String> roles) {}
}
