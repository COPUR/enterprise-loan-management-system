package com.amanahfi.cbdc.journeys.infrastructure.security.iam;

import com.amanahfi.cbdc.journeys.domain.iam.CbdcRole;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads CBDC duty roles from Keycloak claims {@code realm_access.roles} and
 * {@code resource_access.<resource-client>.roles}. Unknown roles are ignored; malformed claims yield no roles.
 */
public class KeycloakRoleConverter {

    private final String resourceClientId;

    public KeycloakRoleConverter(String resourceClientId) {
        if (resourceClientId == null || resourceClientId.isBlank()) {
            throw new IllegalArgumentException("resourceClientId is required");
        }
        this.resourceClientId = resourceClientId;
    }

    public String resourceClientId() {
        return resourceClientId;
    }

    public Set<CbdcRole> roles(Map<String, ?> claims) {
        EnumSet<CbdcRole> out = EnumSet.noneOf(CbdcRole.class);
        if (claims == null) {
            return out;
        }
        collect(claims.get("realm_access"), out);
        Object resourceAccess = claims.get("resource_access");
        if (resourceAccess instanceof Map<?, ?> clients) {
            collect(clients.get(resourceClientId), out);
        }
        return out;
    }

    public Set<String> roleNames(Map<String, ?> claims) {
        Set<String> names = new LinkedHashSet<>();
        roles(claims).forEach(r -> names.add(r.claimName()));
        return names;
    }

    public List<GrantedAuthority> authorities(Map<String, ?> claims) {
        return roles(claims).stream().<GrantedAuthority>map(r -> new SimpleGrantedAuthority(r.authority())).toList();
    }

    private static void collect(Object access, Set<CbdcRole> out) {
        if (!(access instanceof Map<?, ?> map)) {
            return;
        }
        if (!(map.get("roles") instanceof Collection<?> roles)) {
            return;
        }
        for (Object role : roles) {
            if (role instanceof String name) {
                Optional<CbdcRole> r = CbdcRole.fromClaim(name);
                r.ifPresent(out::add);
            }
        }
    }
}
