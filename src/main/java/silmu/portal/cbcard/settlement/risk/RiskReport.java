package silmu.portal.cbcard.settlement.risk;

import java.util.List;

public record RiskReport(RiskCriteriaForm criteria, boolean configured, List<RiskRow> rows) {}
