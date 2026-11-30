package silmu.portal.permission;

import java.util.*;
import silmu.portal.auth.AdminPrincipal;

public record PortalAccess(AdminPrincipal admin, List<Page> pages,
                           Map<String, Set<PermissionAction>> grants) {
    public boolean allows(String pageCode, PermissionAction action) {
        return grants.getOrDefault(pageCode, Set.of()).contains(action);
    }
    public Optional<Page> byUrl(String url) {
        return pages.stream().filter(p -> url.equals(p.getUrl()) && "ADMIN".equals(p.getType())).findFirst();
    }
}
