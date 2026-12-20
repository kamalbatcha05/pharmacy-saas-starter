package com.pharmacysaas.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SecurityConfigCorsTest {
    @Test
    void acceptsCommaSeparatedOriginsAndTrimsWhitespaceAndTrailingSlash() {
        CorsConfigurationSource source = new SecurityConfig()
                .corsConfigurationSource("https://pharmacy.example.com/, https://preview.example.com");
        CorsConfiguration configuration = source.getCorsConfiguration(new MockHttpServletRequest());

        assertEquals(
                java.util.List.of("https://pharmacy.example.com", "https://preview.example.com"),
                configuration.getAllowedOrigins());
    }
}
