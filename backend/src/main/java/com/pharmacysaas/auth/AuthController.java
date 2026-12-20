package com.pharmacysaas.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Sign in and obtain a JWT access token.")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in", description = "Authenticate a Super Admin or tenant user. The returned accessToken can be used with Swagger's Authorize button.")
    public AuthService.LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(new AuthService.LoginRequest(request.email(), request.password(), request.tenantId()));
    }

    public record LoginRequest(@NotBlank @Email String email, @NotBlank @Size(min = 8) String password,
                               java.util.UUID tenantId) {}
}
