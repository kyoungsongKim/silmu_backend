package silmu.portal.cbcard.settlement.risk;

import java.io.*;
import java.time.*;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

@Service
public class RiskExcelService {
    private final MessageSource messages;
    private final Clock clock;
    public RiskExcelService(MessageSource messages, Clock clock) { this.messages = messages; this.clock = clock; }

    public byte[] export(int year, List<RiskRow> rows, RiskCriteriaForm rule, boolean configured, Locale locale) throws IOException {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet(message("p.CB-SET-06", locale));
            String[] keys = {"col.name", "col.unit", "risk.missing", "risk.payment", "risk.evidence",
                    "risk.personal", "risk.score", "risk.grade"};
            var header = sheet.createRow(0);
            for (int i = 0; i < keys.length; i++) header.createCell(i).setCellValue(message(keys[i], locale));
            int index = 1;
            for (var item : rows) {
                var row = sheet.createRow(index++);
                row.createCell(0).setCellValue(item.name());
                row.createCell(1).setCellValue(item.businessUnitName());
                row.createCell(2).setCellValue(item.missingCount());
                number(row, 3, item.paymentCount()); number(row, 4, item.evidenceCount());
                number(row, 5, item.personalCount()); number(row, 6, item.score());
                row.createCell(7).setCellValue(item.grade().length() == 1 ? item.grade() : message("risk.status." + item.grade(), locale));
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0, Math.max(0, index - 1), 0, 7));
            for (int i = 0; i < keys.length; i++) sheet.setColumnWidth(i, 22 * 256);

            var criteria = workbook.createSheet(message("risk.criteria", locale));
            criteria.createRow(0).createCell(0).setCellValue(year);
            criteria.createRow(1).createCell(0).setCellValue(LocalDateTime.now(clock).toString() + " KST");
            criteria.createRow(2).createCell(0).setCellValue(message("risk.autoHelp", locale));
            if (configured) {
                String[] metrics = {"risk.missing", "risk.payment", "risk.evidence", "risk.personal"};
                Integer[] weights = {rule.missingWeight(), rule.paymentWeight(), rule.evidenceWeight(), rule.personalWeight()};
                for (int i = 0; i < metrics.length; i++) {
                    var row = criteria.createRow(4 + i); row.createCell(0).setCellValue(message(metrics[i], locale));
                    row.createCell(1).setCellValue(weights[i]);
                }
                Long[] maximums = {rule.aMax(), rule.bMax(), rule.cMax(), rule.dMax(), rule.eMax()};
                for (int i = 0; i < maximums.length; i++) {
                    var row = criteria.createRow(9 + i); row.createCell(0).setCellValue(String.valueOf((char) ('A' + i)));
                    row.createCell(1).setCellValue(maximums[i]);
                }
                var last = criteria.createRow(14); last.createCell(0).setCellValue("F");
                last.createCell(1).setCellValue("> " + rule.eMax());
                criteria.createRow(16).createCell(0).setCellValue("version: " + rule.version());
            } else criteria.createRow(4).createCell(0).setCellValue(message("risk.status.UNCONFIGURED", locale));
            criteria.setColumnWidth(0, 65 * 256); criteria.setColumnWidth(1, 22 * 256);
            workbook.write(output);
            return output.toByteArray();
        }
    }
    private void number(Row row, int column, Number value) {
        if (value != null) row.createCell(column).setCellValue(value.doubleValue());
    }
    private String message(String key, Locale locale) { return messages.getMessage(key, null, locale); }
}
