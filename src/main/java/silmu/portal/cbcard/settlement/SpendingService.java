package silmu.portal.cbcard.settlement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service @Transactional(readOnly=true)
public class SpendingService {
    public static final List<String> CATEGORIES=List.of("WELFARE","ENTERTAINMENT","SUPPLIES","OTHER","UNCLASSIFIED");
    public record UserTotal(long id,String name,String unit,Map<String,BigDecimal> amounts,BigDecimal total) {}
    public record Ranking(String name,BigDecimal amount) {}
    public record MonthBar(int month,BigDecimal amount,int height) {}
    public record Trend(List<MonthBar> months,BigDecimal total,boolean negative) {}
    public record Report(List<UserTotal> users,List<Ranking> units,List<Ranking> categories,Map<String,BigDecimal> amounts,BigDecimal total,Trend trend) {}
    private final SpendingRepository repository;
    public SpendingService(SpendingRepository repository){this.repository=repository;}
    public Report report(int year,Integer month,Long unit) {
        if(year<1900||year>9998||(month!=null&&(month<1||month>12))||(unit!=null&&unit<1))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        LocalDate from=LocalDate.of(year,month==null?1:month,1),until=month==null?from.plusYears(1):from.plusMonths(1);
        var rows=repository.totals(from,until,unit);
        Map<Long,Map<String,BigDecimal>> users=new LinkedHashMap<>();
        Map<Long,SpendingRepository.Amount> identities=new HashMap<>();
        Map<Long,BigDecimal> units=new HashMap<>();Map<Long,String> unitNames=new HashMap<>();
        Map<String,BigDecimal> amounts=emptyAmounts();
        for(var row:rows){
            identities.put(row.userId(),row);
            users.computeIfAbsent(row.userId(),id->emptyAmounts()).merge(row.category(),row.amount(),BigDecimal::add);
            units.merge(row.unitId(),row.amount(),BigDecimal::add);unitNames.put(row.unitId(),row.unit());
            amounts.merge(row.category(),row.amount(),BigDecimal::add);
        }
        var userTotals=users.entrySet().stream().map(e->{var identity=identities.get(e.getKey());
            return new UserTotal(e.getKey(),identity.name(),identity.unit(),Map.copyOf(e.getValue()),sum(e.getValue().values()));})
            .sorted(Comparator.comparing(UserTotal::total).reversed().thenComparing(UserTotal::name).thenComparingLong(UserTotal::id)).toList();
        var unitTotals=units.entrySet().stream().map(e->new Ranking(unitNames.get(e.getKey()),e.getValue()))
            .sorted(Comparator.comparing(Ranking::amount).reversed().thenComparing(Ranking::name)).toList();
        return new Report(userTotals,unitTotals,rank(amounts),Map.copyOf(amounts),sum(amounts.values()),trend(year,unit));
    }
    private Trend trend(int year,Long unit) {
        Map<Integer,BigDecimal> amounts=new HashMap<>();repository.monthlyTotals(year,unit).forEach(m->amounts.put(m.month(),m.amount()));
        BigDecimal maximum=amounts.values().stream().map(BigDecimal::abs).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        List<MonthBar> months=new ArrayList<>();
        for(int month=1;month<=12;month++){
            BigDecimal amount=amounts.getOrDefault(month,BigDecimal.ZERO);
            int height=maximum.signum()==0?0:amount.abs().multiply(BigDecimal.valueOf(100)).divide(maximum,0,java.math.RoundingMode.HALF_UP).intValue();
            months.add(new MonthBar(month,amount,amount.signum()==0?0:Math.max(1,height)));
        }
        return new Trend(List.copyOf(months),sum(amounts.values()),amounts.values().stream().anyMatch(a->a.signum()<0));
    }
    private Map<String,BigDecimal> emptyAmounts(){var map=new LinkedHashMap<String,BigDecimal>();CATEGORIES.forEach(c->map.put(c,BigDecimal.ZERO));return map;}
    private BigDecimal sum(Collection<BigDecimal> values){return values.stream().reduce(BigDecimal.ZERO,BigDecimal::add);}
    private List<Ranking> rank(Map<String,BigDecimal> values){return values.entrySet().stream().map(e->new Ranking(e.getKey(),e.getValue()))
        .sorted(Comparator.comparing(Ranking::amount).reversed().thenComparing(Ranking::name)).toList();}
}
