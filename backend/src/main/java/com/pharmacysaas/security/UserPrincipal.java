package com.pharmacysaas.security;

import java.util.Set;
import java.util.UUID;

public record UserPrincipal(UUID id, String email, UUID tenantId, Set<String> roles) {}
