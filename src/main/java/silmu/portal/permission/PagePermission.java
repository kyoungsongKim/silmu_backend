package silmu.portal.permission;

import jakarta.persistence.*;

@Entity
@Table(name = "page_permission")
public class PagePermission {
    @Id private Long id;
    @Column(name = "page_id") private Long pageId;
    @Column(name = "role_group_id") private Long roleGroupId;
    @Column(name = "admin_user_id") private Long adminUserId;
    @Column(name = "can_view") private Boolean view;
    @Column(name = "can_create") private Boolean create;
    @Column(name = "can_edit") private Boolean edit;
    @Column(name = "can_delete") private Boolean delete;
    @Column(name = "can_download") private Boolean download;
    @Column(name = "can_send") private Boolean send;
    protected PagePermission() {}
    public Long getPageId() { return pageId; }
    public Boolean value(PermissionAction action) {
        return switch (action) {
            case VIEW -> view; case CREATE -> create; case EDIT -> edit;
            case DELETE -> delete; case DOWNLOAD -> download; case SEND -> send;
        };
    }
}
