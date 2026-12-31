package silmu.portal.cbcard.contract;

import jakarta.persistence.*;
import java.time.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity @Table(name="contract")
public class ContractRecord {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    Long templateId;
    @JdbcTypeCode(SqlTypes.LONGVARCHAR) @Column(columnDefinition="json") String contentSnapshot;
    @JdbcTypeCode(SqlTypes.CHAR) String tokenHash;
    byte[] tokenEnc;
    Long createdBy;
    String rejectionReason;
    @Version Long version;
    boolean deleted;
    private Long cardUserId;
    private String status;
    private LocalDate contractStart;
    private LocalDate contractEnd;
    private LocalDateTime sentAt;
    private LocalDateTime signedAt;
    private LocalDateTime expiresAt;
    protected ContractRecord() {}
    public Long getId(){return id;}
    public boolean isDeleted(){return deleted;}
    public Long getCardUserId(){return cardUserId;}
    public String getStatus(){return status;}
    public LocalDate getContractStart(){return contractStart;}
    public LocalDate getContractEnd(){return contractEnd;}
    public LocalDateTime getSignedAt(){return signedAt;}
    public Long getVersion(){return version;}
    public String getContentSnapshot(){return contentSnapshot;}
    public String getTokenHash(){return tokenHash;}
    public LocalDateTime getExpiresAt(){return expiresAt;}
    public Long getTemplateId(){return templateId;}
    public LocalDateTime getSentAt(){return sentAt;}
    public String getRejectionReason(){return rejectionReason;}
    void draft(long template,long user,String content,LocalDate start,LocalDate end,long actor){templateId=template;cardUserId=user;contentSnapshot=content;contractStart=start;contractEnd=end;createdBy=actor;status="DRAFT";}
    void send(String hash,byte[] encrypted,LocalDateTime now,LocalDateTime until){tokenHash=hash;tokenEnc=encrypted;sentAt=now;expiresAt=until;status="SENT";}
    void viewed(){if("SENT".equals(status))status="VIEWED";}
    void sign(LocalDateTime now){status="SIGNED";signedAt=now;}
    void status(String value){status=value;}
    public int year(){return contractStart!=null?contractStart.getYear():signedAt!=null?signedAt.getYear():0;}
}
