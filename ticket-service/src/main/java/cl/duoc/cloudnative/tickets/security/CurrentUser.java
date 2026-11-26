package cl.duoc.cloudnative.tickets.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Datos del usuario autenticado sacados del JWT. */
public record CurrentUser(String id, String name, String email, boolean admin, String token) {

    public static CurrentUser get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof JwtAuthenticationToken jwtAuth)) {
            throw new IllegalStateException("No hay un JWT en el contexto de seguridad");
        }
        Jwt jwt = jwtAuth.getToken();
        String id = jwt.hasClaim("oid") ? jwt.getClaimAsString("oid") : jwt.getSubject();
        String email = jwt.hasClaim("emails") && !jwt.getClaimAsStringList("emails").isEmpty()
                ? jwt.getClaimAsStringList("emails").get(0)
                : jwt.getClaimAsString("email");
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        return new CurrentUser(id, jwt.getClaimAsString("name"), email, admin, jwt.getTokenValue());
    }
}
