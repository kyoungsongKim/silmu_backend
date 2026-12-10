package silmu.portal.cbcard.settlement;

import java.time.*;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PointHistoryService {
    private final PointHistoryRepository repository;private final Clock clock;
    public PointHistoryService(PointHistoryRepository repository,Clock clock){this.repository=repository;this.clock=clock;}
    @Transactional(readOnly=true) public PointModels.History history(Integer selected,int month,Long user,Long card,String search,int summaryPage,int movementPage) {
        int year=selected==null?LocalDate.now(clock).getYear():selected;String query=Objects.toString(search,"").strip();
        if(year<1900||year>9999||month<0||month>12||user!=null&&user<=0||card!=null&&card<=0||query.length()>100||summaryPage<0||summaryPage>1000000||movementPage<0||movementPage>1000000)MasterService.bad("pp.invalid");
        String from=YearMonth.of(year,month==0?1:month).toString(),to=YearMonth.of(year,month==0?12:month).toString();
        return repository.history(year,from,to,user,card,query,summaryPage,movementPage);
    }
}
