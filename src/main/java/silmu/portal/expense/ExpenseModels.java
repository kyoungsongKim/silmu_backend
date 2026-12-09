package silmu.portal.expense;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class ExpenseModels {
    private ExpenseModels() {}
    public enum Kind { PLAN, REPORT, EXPENSE }
    public record Day(LocalDate date, @Size(max=10000) String content, @Size(max=2000) String reference) {}
    public record Line(@Size(max=100) String category, @Size(max=30) String receiptNo,
        @Size(max=100) String relationship, @Size(max=100) String name, LocalDate date,
        @Size(max=100) String item, @Size(max=100) String business, @Size(max=255) String project,
        @Size(max=2000) String content, @Size(max=255) String merchant, @Size(max=30) String businessNo,
        BigDecimal amount, @Size(max=100) String evidenceType, @Size(max=500) String remark) {}
    public record Form(@NotNull Kind kind, @NotBlank @Size(max=100) String name,
        @NotBlank @Size(max=150) String department, @NotNull LocalDate documentDate,
        @Size(max=7) String month, LocalDate startDate, LocalDate endDate,
        @Size(max=255) String client, @Size(max=255) String project, @Size(max=10000) String notes,
        @Size(max=60) List<@NotNull @Valid Day> days, @Size(max=68) List<@NotNull @Valid Line> lines) {
        public Form { days=days==null?List.of():List.copyOf(days); lines=lines==null?List.of():List.copyOf(lines); }
    }
    public record Save(@NotNull @Valid Form form, @PositiveOrZero Long version) {}
    public record Evidence(long id, String name, long size) {}
    public record Detail(long id, long version, Form form, List<Evidence> evidence, String fileName) {}
    public record Summary(long id, long version, Kind kind, String name, String department, LocalDate date, String month) {}
    public record File(String name, String type, byte[] bytes) {}
    public record Upload(String name, byte[] bytes) {}
}
