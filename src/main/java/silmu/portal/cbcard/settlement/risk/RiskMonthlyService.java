package silmu.portal.cbcard.settlement.risk;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static silmu.portal.cbcard.settlement.MasterService.bad;

@Service
public class RiskMonthlyService {
    private final RiskService risks;private final RiskDetailRepository repository;
    public RiskMonthlyService(RiskService risks,RiskDetailRepository repository){this.risks=risks;this.repository=repository;}
    @Transactional(readOnly=true)
    public RiskMonthlyForm form(long user,int year) {
        var annual=risks.assessment(user,year);var form=new RiskMonthlyForm();
        form.setVersion(annual.version());form.setNote(annual.note());
        int payment=0,evidence=0,personal=0;
        for(var m:repository.months(user,year)) {
            var input=form.getMonths().get(m.month()-1);input.setPayment(m.payment());input.setEvidence(m.evidence());input.setPersonal(m.personal());
            payment+=m.payment();evidence+=m.evidence();personal+=m.personal();
        }
        form.setPaymentUnknown((annual.paymentCount()==null?0:annual.paymentCount())-payment);
        form.setEvidenceUnknown((annual.evidenceCount()==null?0:annual.evidenceCount())-evidence);
        form.setPersonalUnknown((annual.personalCount()==null?0:annual.personalCount())-personal);
        return form;
    }
    @Transactional
    public void save(long user,int year,RiskMonthlyForm form,long actor,String ip) {
        List<RiskDetailRepository.MonthCount> months=new ArrayList<>();
        int payment=form.getPaymentUnknown(),evidence=form.getEvidenceUnknown(),personal=form.getPersonalUnknown();
        for(int i=0;i<12;i++) {
            var m=form.getMonths().get(i);payment+=m.getPayment();evidence+=m.getEvidence();personal+=m.getPersonal();
            months.add(new RiskDetailRepository.MonthCount(i+1,m.getPayment(),m.getEvidence(),m.getPersonal()));
        }
        if(payment>1000000||evidence>1000000||personal>1000000)bad("risk.monthTotalLimit");
        // Save the same assessment version first, then replace its month breakdown atomically.
        risks.saveMonthlyAssessment(user,year,new RiskAssessmentForm(form.getVersion(),payment,evidence,personal,form.getNote()),actor,ip);
        repository.replace(user,year,months);
    }
}
