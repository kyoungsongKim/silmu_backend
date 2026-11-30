package silmu.portal.cbcard.settlement.risk;

import jakarta.persistence.*;

@Entity @Table(name = "card_user")
public class RiskCardUser {
    @Id private Long id;
    private String name;
    protected RiskCardUser() {}
    public Long getId() { return id; }
    public String getName() { return name; }
}
