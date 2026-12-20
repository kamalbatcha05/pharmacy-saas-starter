package com.pharmacysaas.tenant;
import java.util.UUID;
/** Set from the authenticated principal after login; never from an untrusted request parameter. */
public final class TenantContext {
 private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();
 private TenantContext(){}
 public static void set(UUID id){ CURRENT.set(id); }
 public static UUID get(){ UUID id=CURRENT.get(); if(id==null) throw new IllegalStateException("Tenant context missing"); return id; }
 public static void clear(){ CURRENT.remove(); }
}
