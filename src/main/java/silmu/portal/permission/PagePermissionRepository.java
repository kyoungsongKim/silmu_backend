package silmu.portal.permission;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PagePermissionRepository extends JpaRepository<PagePermission, Long> {
    List<PagePermission> findByAdminUserId(Long id);
    List<PagePermission> findByRoleGroupId(Long id);
}
