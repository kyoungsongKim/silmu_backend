package silmu.portal.cbcard.settlement.risk;

import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import silmu.portal.common.AuditService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RiskService {
    private final RiskCriteriaRepository criteria;
    private final RiskAssessmentRepository assessments;
    private final RiskCardUserRepository users;
    private final AuditService audit;
    private final Clock clock;
    private final RiskDetailRepository details;

    public RiskService(RiskCriteriaRepository criteria, RiskAssessmentRepository assessments,
                       RiskCardUserRepository users, AuditService audit, Clock clock,RiskDetailRepository details) {
        this.criteria = criteria; this.assessments = assessments; this.users = users;
        this.audit = audit; this.clock = clock;this.details=details;
    }

    @Transactional(readOnly = true)
    public RiskCriteriaForm criteria() { return criteria.findById(1L).orElseThrow().form(); }

    @Transactional(readOnly = true)
    public boolean configured() { return criteria.findById(1L).orElseThrow().configured(); }

    @Transactional
    public void saveCriteria(RiskCriteriaForm form, long actor, String ip) {
        var entity = criteria.findById(1L).orElseThrow();
        if (!Objects.equals(entity.form().version(), form.version()))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        entity.update(form, actor, LocalDateTime.now(clock));
        audit.record(actor, "RISK_CRITERIA_UPDATE", "risk_criteria:1", ip);
    }

    @Transactional(readOnly = true)
    public List<RiskRow> rows(int year, Long unit, String grade) {
        return report(year, unit, grade).rows();
    }

    @Transactional(readOnly = true)
    public RiskReport report(int year, Long unit, String grade) {
        var rule = criteria.findById(1L).orElseThrow();
        var inputs = assessments.findByEvaluationYear(year).stream()
                .collect(Collectors.toMap(RiskAssessment::getCardUserId, Function.identity()));
        List<RiskRow> rows = new ArrayList<>();
        for (var user : users.candidates(year + "-01", year + "-12", LocalDateTime.now(clock))) {
            if (unit != null && !unit.equals(user.getBusinessUnitId())) continue;
            var input = inputs.get(user.getId());
            Long score = null;
            String actualGrade = rule.configured() ? "UNASSESSED" : "UNCONFIGURED";
            if (rule.configured() && input != null) {
                score = RiskCalculator.score(rule.form(), user.getMissingCount(),
                        input.getPaymentCount(), input.getEvidenceCount(), input.getPersonalCount());
                actualGrade = RiskCalculator.grade(rule.form(), score);
            }
            if (user.getCreatedAt() != null && user.getCreatedAt().getYear() == year) actualGrade = "F";
            if (grade != null && !grade.isBlank() && !grade.equals(actualGrade)) continue;
            rows.add(new RiskRow(user.getId(), user.getName(), user.getBusinessUnitId(), user.getBusinessUnitName(),
                    user.getMissingCount(), input == null ? null : input.getPaymentCount(),
                    input == null ? null : input.getEvidenceCount(), input == null ? null : input.getPersonalCount(),
                    score, actualGrade));
        }
        rows.sort(Comparator.comparing(RiskRow::score, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(RiskRow::name).thenComparingLong(RiskRow::userId));
        return new RiskReport(rule.form(), rule.configured(), rows);
    }

    @Transactional(readOnly = true)
    public RiskAssessmentForm assessment(long userId, int year) {
        user(userId);
        return assessments.findByCardUserIdAndEvaluationYear(userId, year)
                .map(RiskAssessment::form).orElse(new RiskAssessmentForm(null, null, null, null, null));
    }

    @Transactional(readOnly = true)
    public RiskCardUser user(long userId) {
        return users.findById(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Transactional
    public void saveAssessment(long userId, int year, RiskAssessmentForm form, long actor, String ip) {
        var months=details.months(userId,year);
        if(months.stream().mapToInt(RiskDetailRepository.MonthCount::payment).sum()>form.paymentCount()
            ||months.stream().mapToInt(RiskDetailRepository.MonthCount::evidence).sum()>form.evidenceCount()
            ||months.stream().mapToInt(RiskDetailRepository.MonthCount::personal).sum()>form.personalCount())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"risk.monthTotalMismatch");
        persistAssessment(userId,year,form,actor,ip);
    }

    @Transactional
    public void saveMonthlyAssessment(long userId,int year,RiskAssessmentForm form,long actor,String ip) {
        persistAssessment(userId,year,form,actor,ip);
    }
    private void persistAssessment(long userId,int year,RiskAssessmentForm form,long actor,String ip) {
        user(userId);
        var entity = assessments.findByCardUserIdAndEvaluationYear(userId, year)
                .orElseGet(() -> new RiskAssessment(userId, year));
        if (!Objects.equals(entity.getVersion(), form.version()))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        entity.update(form, actor, LocalDateTime.now(clock));
        assessments.saveAndFlush(entity);
        audit.record(actor, "RISK_ASSESSMENT_UPDATE", "card_user:" + userId + ":" + year, ip);
    }
}
