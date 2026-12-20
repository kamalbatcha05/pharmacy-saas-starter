package com.pharmacysaas.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class BootstrapSuperAdmin implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String name;
    private final String password;

    public BootstrapSuperAdmin(JdbcTemplate jdbc, PasswordEncoder passwordEncoder,
                               @Value("${app.bootstrap.superadmin.email:}") String email,
                               @Value("${app.bootstrap.superadmin.name:}") String name,
                               @Value("${app.bootstrap.superadmin.password:}") String password) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.email = email.trim().toLowerCase();
        this.name = name.trim();
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() && name.isBlank() && password.isBlank()) return;
        if (email.isBlank() || name.isBlank() || password.isBlank()) {
            throw new IllegalStateException("Configure SUPERADMIN_EMAIL, SUPERADMIN_NAME, and SUPERADMIN_PASSWORD together");
        }
        if (password.length() < 12) {
            throw new IllegalStateException("SUPERADMIN_PASSWORD must contain at least 12 characters");
        }
        Integer existing = jdbc.queryForObject(
                "SELECT count(*) FROM system_admins WHERE lower(email) = ?", Integer.class, email);
        if (existing == null || existing == 0) {
            jdbc.update("INSERT INTO system_admins(id, email, password_hash, full_name) VALUES (?, ?, ?, ?)",
                    UUID.randomUUID(), email, passwordEncoder.encode(password), name);
        }
    }
}
