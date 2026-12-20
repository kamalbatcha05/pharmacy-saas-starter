package com.pharmacysaas.common.api;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Contact;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.servers.Server;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
        servers = @Server(url = "/", description = "Current API host"),
        info = @Info(
                title = "MedStock Pharmacy API",
                version = "v1",
                description = """
                        Multi-tenant pharmacy management API.

                        Tenant administrators can view their organization dashboard, manage shops and team users.
                        Super Admins can view tenant workspaces and manage per-shop subscriptions.
                        Shop inventory operations require an active subscription.
                        Assigned Shop Admins and Pharmacists can run POS checkout for their shops.
                        UPI QR payments are manually verified; no payment gateway is connected.
                        """,
                contact = @Contact(name = "MedStock API Support")
        )
)
@SecurityScheme(
        name = "bearerAuth",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT",
        description = "Sign in using POST /api/v1/auth/login and enter the returned accessToken."
)
public class OpenApiConfig {}
