package silmu.portal.system;

import jakarta.persistence.*;

@Entity
@Table(name = "setting")
public class Setting {
    @Id @Column(name = "`key`") private String key;
    @Column(name = "`value`") private String value;
    protected Setting() {}
    public String getValue() { return value; }
}
