package silmu.portal.cbcard.settlement.risk;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;

public class RiskMonthlyForm {
    @Min(0) private Long version;
    @NotNull @Min(0) @Max(1000000) private Integer paymentUnknown=0;
    @NotNull @Min(0) @Max(1000000) private Integer evidenceUnknown=0;
    @NotNull @Min(0) @Max(1000000) private Integer personalUnknown=0;
    @Size(max=1000) private String note;
    @NotNull @Size(min=12,max=12) @Valid private List<Month> months=new ArrayList<>();
    public RiskMonthlyForm(){for(int m=1;m<=12;m++)months.add(new Month());}
    public static class Month {
        @NotNull @Min(0) @Max(1000000) private Integer payment=0;
        @NotNull @Min(0) @Max(1000000) private Integer evidence=0;
        @NotNull @Min(0) @Max(1000000) private Integer personal=0;
        public Integer getPayment(){return payment;} public void setPayment(Integer v){payment=v;}
        public Integer getEvidence(){return evidence;} public void setEvidence(Integer v){evidence=v;}
        public Integer getPersonal(){return personal;} public void setPersonal(Integer v){personal=v;}
    }
    public Long getVersion(){return version;} public void setVersion(Long v){version=v;}
    public Integer getPaymentUnknown(){return paymentUnknown;} public void setPaymentUnknown(Integer v){paymentUnknown=v;}
    public Integer getEvidenceUnknown(){return evidenceUnknown;} public void setEvidenceUnknown(Integer v){evidenceUnknown=v;}
    public Integer getPersonalUnknown(){return personalUnknown;} public void setPersonalUnknown(Integer v){personalUnknown=v;}
    public String getNote(){return note;} public void setNote(String v){note=v;}
    public List<Month> getMonths(){return months;} public void setMonths(List<Month> v){months=v;}
}
