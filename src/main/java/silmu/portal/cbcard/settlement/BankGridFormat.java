package silmu.portal.cbcard.settlement;

import static silmu.portal.cbcard.settlement.MasterService.bad;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import silmu.portal.common.SecretCrypto;

/** The bank's grid_exceldata workbook has no approval number or account column. */
public final class BankGridFormat {
    public static final String CODE = "BANK_GRID";
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("uuuu.MM.dd HH:mm:ss")
            .withResolverStyle(java.time.format.ResolverStyle.STRICT);
    public record Entry(LocalDateTime timestamp, String merchant, BigDecimal withdrawal,
                        BigDecimal deposit, String reference) {}

    private BankGridFormat() {}

    public static List<Entry> parse(List<List<String>> table) {
        if (table.isEmpty()) bad("cb.bankHeaders");
        var header = table.getFirst().stream().map(String::trim).toList();
        Map<String, Integer> columns = new HashMap<>();
        for (String name : List.of("거래일시", "적요", "입금액", "출금액", "내용", "잔액")) {
            int index = header.indexOf(name);
            if (index < 0 || header.lastIndexOf(name) != index) bad("cb.bankHeaders");
            columns.put(name, index);
        }
        List<Entry> result = new ArrayList<>();
        for (var row : table.subList(1, table.size())) {
            if (row.stream().allMatch(String::isBlank)) continue;
            String timestamp = cell(row, columns, "거래일시");
            // The exported grid ends in two summary rows, both labelled 합계.
            if (timestamp.equals("합계")) continue;
            try {
                LocalDateTime date = timestamp.matches("[0-9]{4}\\.[0-9]{2}\\.[0-9]{2} .*")
                        ? LocalDateTime.parse(timestamp, TIMESTAMP)
                        : timestamp.contains("T") ? LocalDateTime.parse(timestamp)
                        : java.time.LocalDate.parse(timestamp).atStartOfDay();
                BigDecimal debit = money(cell(row, columns, "출금액"));
                BigDecimal credit = money(cell(row, columns, "입금액"));
                if (debit.signum() < 0 || credit.signum() < 0 || debit.signum() > 0 && credit.signum() > 0)
                    bad("cb.bankAmount");
                String description = cell(row, columns, "적요");
                String merchant = cell(row, columns, "내용");
                if (merchant.isBlank()) merchant = description;
                if (merchant.isBlank() || merchant.length() > 255) bad("cb.mappingInvalid");
                // Row numbers change when the bank changes sorting; timestamp and balance do not.
                String reference = "BANK:" + SecretCrypto.digest(date + "|" + description + "|" + merchant
                        + "|" + debit + "|" + credit + "|" + money(cell(row, columns, "잔액")));
                result.add(new Entry(date, merchant, debit, credit, reference));
            } catch (org.springframework.web.server.ResponseStatusException ex) { throw ex; }
            catch (RuntimeException ex) { bad("cb.mappingInvalid"); }
        }
        return result;
    }

    private static String cell(List<String> row, Map<String, Integer> columns, String key) {
        int index = columns.get(key);
        return index < row.size() ? row.get(index).trim() : "";
    }

    private static BigDecimal money(String value) {
        var amount = new BigDecimal(value.isBlank() ? "0" : value.replace(",", "").replace("₩", "").trim())
                .setScale(0, java.math.RoundingMode.UNNECESSARY);
        if (amount.precision() > 15) bad("cb.bankAmount");
        return amount;
    }
}
