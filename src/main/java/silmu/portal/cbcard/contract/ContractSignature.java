package silmu.portal.cbcard.contract;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
@Entity @Table(name="signature")
public class ContractSignature {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    Long contractId;String imagePath;String typedName;LocalDateTime signedAt;String ip;String userAgent;
    @JdbcTypeCode(SqlTypes.CHAR) String docHash;
    String pdfPath;
    String agentName;String agentImagePath;
}
