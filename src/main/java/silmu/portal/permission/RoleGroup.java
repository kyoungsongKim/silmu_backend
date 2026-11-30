package silmu.portal.permission;

import jakarta.persistence.*;

@Entity
@Table(name = "role_group")
public class RoleGroup {
    @Id private Long id;
    @Column(name = "super_admin") private boolean superAdmin;
    protected RoleGroup() {}
    public boolean isSuperAdmin() { return superAdmin; }
}
