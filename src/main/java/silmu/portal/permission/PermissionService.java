package silmu.portal.permission;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import silmu.portal.auth.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PermissionService {
    private final AdminUserRepository admins;
    private final RoleGroupRepository groups;
    private final PageRepository pages;
    private final PagePermissionRepository permissions;

    public PermissionService(AdminUserRepository admins, RoleGroupRepository groups,
                             PageRepository pages, PagePermissionRepository permissions) {
        this.admins = admins; this.groups = groups; this.pages = pages; this.permissions = permissions;
    }

    @Transactional(readOnly = true)
    public PortalAccess access(long adminId) {
        var admin = admins.findById(adminId).filter(AdminUser::active).orElse(null);
        if (admin == null) return new PortalAccess(null, List.of(), Map.of());
        var group = groups.findById(admin.getRoleGroupId()).orElseThrow();
        var all = pages.findAllByOrderBySortAscIdAsc();
        var index = all.stream().collect(Collectors.toMap(Page::getId, Function.identity()));
        var own = index(permissions.findByAdminUserId(adminId));
        var inherited = index(permissions.findByRoleGroupId(admin.getRoleGroupId()));
        Map<String, Set<PermissionAction>> grants = new HashMap<>();
        for (Page page : all) {
            if (!Set.of("ADMIN", "FOLDER").contains(page.getType())) continue;
            boolean superOnly = chain(page, index).stream().anyMatch(Page::isSuperOnly);
            EnumSet<PermissionAction> allowed = EnumSet.noneOf(PermissionAction.class);
            for (var action : PermissionAction.values()) {
                if (group.isSuperAdmin() || (!superOnly &&
                        resolve(page, action, index, own, inherited))) allowed.add(action);
            }
            grants.put(page.getCode(), allowed);
        }
        return new PortalAccess(new AdminPrincipal(admin.getId(), admin.getLoginId(), admin.getName()), all, grants);
    }

    public boolean allowed(long adminId, String pageCode, PermissionAction action) {
        var access = access(adminId);
        return access.allows(pageCode, PermissionAction.VIEW) && access.allows(pageCode, action);
    }

    private Map<Long, PagePermission> index(List<PagePermission> rows) {
        return rows.stream().collect(Collectors.toMap(PagePermission::getPageId, Function.identity()));
    }

    private boolean resolve(Page page, PermissionAction action, Map<Long, Page> pages,
                            Map<Long, PagePermission> own, Map<Long, PagePermission> group) {
        var chain = chain(page, pages);
        for (var rules : List.of(own, group)) {
            for (var ancestor : chain) {
                var row = rules.get(ancestor.getId());
                if (row != null && row.value(action) != null) return row.value(action);
            }
        }
        return false;
    }

    private List<Page> chain(Page page, Map<Long, Page> pages) {
        List<Page> chain = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        while (page != null && visited.add(page.getId())) {
            chain.add(page);
            page = pages.get(page.getParentId());
        }
        return chain;
    }
}
