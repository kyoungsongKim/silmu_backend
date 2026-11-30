package silmu.portal.permission;

import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class NavigationService {
    public List<MenuNode> menu(PortalAccess access, Page current) {
        return children(access, null, current, new HashSet<>());
    }

    private List<MenuNode> children(PortalAccess access, Long parent, Page current, Set<Long> ancestors) {
        List<MenuNode> result = new ArrayList<>();
        for (var page : access.pages()) {
            if (!Objects.equals(parent, page.getParentId()) || !page.isMenuVisible() || ancestors.contains(page.getId())) continue;
            var next = new HashSet<>(ancestors); next.add(page.getId());
            var nested = children(access, page.getId(), current, next);
            boolean folder = "FOLDER".equals(page.getType());
            if (folder ? nested.isEmpty() : !access.allows(page.getCode(), PermissionAction.VIEW)) continue;
            boolean open = page.getId().equals(current.getId()) || containsCurrent(access, page, current);
            result.add(new MenuNode(page, nested, open));
        }
        return result;
    }

    private boolean containsCurrent(PortalAccess access, Page ancestor, Page current) {
        Set<Long> visited = new HashSet<>();
        while (current != null && visited.add(current.getId())) {
            if (ancestor.getId().equals(current.getId())) return true;
            Long parent = current.getParentId();
            current = access.pages().stream().filter(p -> p.getId().equals(parent)).findFirst().orElse(null);
        }
        return false;
    }

    public List<Page> breadcrumb(PortalAccess access, Page current) {
        LinkedList<Page> result = new LinkedList<>();
        Set<Long> visited = new HashSet<>();
        while (current != null && visited.add(current.getId())) {
            result.addFirst(current);
            Long parent = current.getParentId();
            current = access.pages().stream().filter(p -> p.getId().equals(parent)).findFirst().orElse(null);
        }
        return result;
    }
}
