package com.pharmacysaas.security;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtService jwtService;
    private final JdbcTemplate jdbc;

    public JwtAuthenticationFilter(JwtService jwtService, JdbcTemplate jdbc) {
        this.jwtService = jwtService;
        this.jdbc = jdbc;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            try {
                UserPrincipal principal = loadActivePrincipal(jwtService.parse(authorization.substring(7)));
                var authorities = principal.roles().stream()
                        .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                        .toList();
                var authentication = new UsernamePasswordAuthenticationToken(principal, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (JwtException | IllegalArgumentException exception) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json");
                response.getWriter().write("{\"message\":\"Invalid, expired, or inactive access token\"}");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private UserPrincipal loadActivePrincipal(UserPrincipal tokenPrincipal) {
        if (tokenPrincipal.tenantId() == null) {
            Integer active = jdbc.queryForObject(
                    "SELECT count(*) FROM system_admins WHERE id = ? AND active = true",
                    Integer.class, tokenPrincipal.id());
            if (active == null || active != 1) {
                throw new IllegalArgumentException("Account is inactive");
            }
            return new UserPrincipal(tokenPrincipal.id(), tokenPrincipal.email(), null, Set.of("SUPERADMIN"));
        }

        Integer active = jdbc.queryForObject("""
                SELECT count(*) FROM app_users
                WHERE id = ? AND tenant_id = ? AND active = true
                """, Integer.class, tokenPrincipal.id(), tokenPrincipal.tenantId());
        if (active == null || active != 1) {
            throw new IllegalArgumentException("Account is inactive");
        }
        Set<String> roles = Set.copyOf(jdbc.queryForList("""
                SELECT r.code FROM roles r
                JOIN user_roles ur ON ur.role_id = r.id
                WHERE ur.user_id = ?
                """, String.class, tokenPrincipal.id()));
        return new UserPrincipal(tokenPrincipal.id(), tokenPrincipal.email(), tokenPrincipal.tenantId(), roles);
    }
}
