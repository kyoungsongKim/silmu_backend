package silmu.portal.cbcard.contract;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
@Entity @Table(name="contract_template")
public class ContractTemplate {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    String name;int version;
    boolean deleted;
    @JdbcTypeCode(SqlTypes.LONGVARCHAR) @Column(columnDefinition="json") String clauses;
    @JdbcTypeCode(SqlTypes.LONGVARCHAR) @Column(columnDefinition="json") String variables;
    String sealPath;
    @JdbcTypeCode(SqlTypes.LONGVARCHAR) @Column(columnDefinition="json") String sheet;
    public Long getId(){return id;}public String getName(){return name;}public int getVersion(){return version;}
}
