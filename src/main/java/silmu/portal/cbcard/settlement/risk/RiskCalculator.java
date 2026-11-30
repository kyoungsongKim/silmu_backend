package silmu.portal.cbcard.settlement.risk;

public final class RiskCalculator {
    private RiskCalculator() {}
    public static long score(RiskCriteriaForm rule, long missing, int payment, int evidence, int personal) {
        return missing * rule.missingWeight() + (long) payment * rule.paymentWeight()
                + (long) evidence * rule.evidenceWeight() + (long) personal * rule.personalWeight();
    }
    public static String grade(RiskCriteriaForm rule, long score) {
        if (score <= rule.aMax()) return "A";
        if (score <= rule.bMax()) return "B";
        if (score <= rule.cMax()) return "C";
        if (score <= rule.dMax()) return "D";
        if (score <= rule.eMax()) return "E";
        return "F";
    }
}
