package silmu.portal.payroll;

import static silmu.portal.payroll.CasModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.*;

public final class CasImportModels {
    private CasImportModels() {}
    public enum Part { AMOUNT, EXTRA }
    public record Source(int year,String filename,byte[] bytes) {}
    public record SheetInfo(int index,String name,int rows,int columns) {}
    public record GridRow(int row,List<String> cells) {}
    public record SheetView(int sheet,String name,int rows,int columns,int offset,List<GridRow> data) {}
    public record Uploaded(String ticket,int year,List<SheetInfo> sheets,SheetView preview) {}
    public record Choice(@Min(1) int row,@NotNull Boolean included,@Positive Long personId,boolean create) {}
    public record Mapping(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{43}") String ticket,@Min(0) int sheet,
        @Min(1) int startRow,@Min(1) int endRow,@Min(0) int nameColumn,
        @NotEmpty @Size(max=100) List<@NotNull @Min(0) Integer> amountColumns,
        @Min(0) Integer codeColumn,@Min(0) Integer agencyColumn,@NotNull Category category,
        @Min(0) @Max(12) int month,@NotNull Part part,@NotNull @Size(max=10000) List<@NotNull @Valid Choice> choices) {}
    public record PersonOption(long id,String code,String name,String agency) {}
    public record MatchRow(int row,String name,String amount,boolean included,String status,Long personId,
        List<Long> candidates,String targetCode,String reason) {}
    public record Change(String code,String name,String agency,int sourceRows,boolean created,String before,String after) {}
    public record Preview(String ticket,long version,int year,Category category,int month,Part part,
        List<MatchRow> rows,List<PersonOption> people,List<Change> changes,int problems,int creates,int updates) {}
    public record Target(String key,Long personId,Long profileVersion,Long amountVersion,Profile profile,
        Values values,List<Long> nameMatches) {}
    public record Plan(int year,Category category,List<Target> targets,int problems) {}
    public record Confirm(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{43}") String ticket,@NotNull @PositiveOrZero Long version) {}
    public record Count(int count) {}
    public record InputRow(int row,String name,String code,String agency,BigDecimal amount,String error) {}
}
