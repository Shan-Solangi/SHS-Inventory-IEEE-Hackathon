package com.inventory;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Signed-in user and role-based permissions (mirrors app/services/rbac.py). */
final class Session {
    static long userId;
    static long ownerId;
    static String role;
    static String name;
    static String email;
    /** HS256 JWT issued at sign-in (claims: sub, iat, exp, role, owner_id). */
    static String token;

    private static final Set<String> ALL = Set.of(
        "dashboard:view", "product:view", "product:write", "category:view", "category:write",
        "supplier:view", "supplier:write", "purchase:view", "purchase:write",
        "purchase_order:view", "purchase_order:write", "purchase_order:receive",
        "sale:view", "sale:write", "sales_return:view", "sales_return:write",
        "stock:view", "analytics:view", "export:view", "audit:view", "user:manage");

    private static final Map<String, Set<String>> ROLES = Map.of(
        "admin", ALL,
        "manager", without(ALL, "user:manage"),
        "staff", Set.of("dashboard:view", "product:view", "category:view", "supplier:view",
            "purchase:view", "purchase:write", "purchase_order:view", "sale:view", "sale:write",
            "sales_return:view", "stock:view", "analytics:view"));

    private Session() {}

    private static Set<String> without(Set<String> s, String p) {
        Set<String> r = new HashSet<>(s);
        r.remove(p);
        return Set.copyOf(r);
    }

    static boolean can(String permission) {
        return role != null && ROLES.getOrDefault(role, Set.of()).contains(permission);
    }

    /** Validates the signed JWT (signature, expiry, claims), then checks the token's role holds the permission. */
    static void require(String permission) {
        if (token == null) throw new AppException("Authentication is required");
        Map<String, String> claims = Jwt.validate(token);
        if (Long.parseLong(claims.get("sub")) != userId || Long.parseLong(claims.get("owner_id")) != ownerId) {
            throw new AppException("Invalid token claims");
        }
        String tokenRole = claims.get("role");
        if (!ROLES.getOrDefault(tokenRole, Set.of()).contains(permission)) {
            throw new AppException("Role '" + tokenRole + "' cannot perform '" + permission + "'");
        }
    }

    static void start(Map<String, Object> user) {
        userId = Db.num(user.get("id"));
        Object wo = user.get("workspace_owner_id");
        ownerId = wo == null ? userId : Db.num(wo);
        role = (String) user.get("role");
        name = (String) user.get("full_name");
        email = (String) user.get("email");
        token = Jwt.issue(userId, role, ownerId);
    }

    /** "Hello Shan Admin" style greeting: first name + role. */
    static String greeting() {
        String first = name == null || name.isBlank() ? "there" : name.trim().split("\\s+")[0];
        String r = role == null ? "" : " " + Character.toUpperCase(role.charAt(0)) + role.substring(1);
        return "Hello " + first + r;
    }

    static void clear() {
        userId = 0;
        ownerId = 0;
        role = null;
        name = null;
        email = null;
        token = null;
    }
}
