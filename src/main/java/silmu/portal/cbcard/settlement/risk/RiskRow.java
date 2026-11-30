package silmu.portal.cbcard.settlement.risk;

public record RiskRow(long userId, String name, long businessUnitId, String businessUnitName,
                      long missingCount, Integer paymentCount, Integer evidenceCount,
                      Integer personalCount, Long score, String grade) {}
