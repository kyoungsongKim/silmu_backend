package silmu.portal.permission;

import jakarta.persistence.*;

@Entity
@Table(name = "page")
public class Page {
    @Id private Long id;
    @Column(name = "page_code") private String code;
    @Column(name = "parent_id") private Long parentId;
    private String url;
    private int sort;
    @Column(name = "page_type") private String type;
    @Column(name = "menu_visible") private boolean menuVisible;
    @Column(name = "super_only") private boolean superOnly;
    private short phase;
    @Column(name = "name_ko") private String nameKo;
    @Column(name = "name_en") private String nameEn;
    @Column(name = "name_vi") private String nameVi;
    @Column(name = "name_th") private String nameTh;
    protected Page() {}
    public Long getId() { return id; }
    public String getCode() { return code; }
    public Long getParentId() { return parentId; }
    public String getUrl() { return url; }
    public int getSort() { return sort; }
    public String getType() { return type; }
    public boolean isMenuVisible() { return menuVisible; }
    public boolean isSuperOnly() { return superOnly; }
    public int getPhase() { return phase; }
    public String label(String language) {
        return switch (language) {
            case "en" -> nameEn; case "vi" -> nameVi; case "th" -> nameTh; default -> nameKo;
        };
    }
}
