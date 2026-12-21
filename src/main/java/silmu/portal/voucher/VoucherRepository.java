package silmu.portal.voucher;

import static silmu.portal.voucher.VoucherEntities.*;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class VoucherRepository {
    @PersistenceContext private EntityManager em;
    public Voucher get(long id,boolean lock) {
        var v=lock?em.find(Voucher.class,id,LockModeType.PESSIMISTIC_WRITE):em.find(Voucher.class,id);
        if(v==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND);return v;
    }
    public Preset preset(long id) {
        var p=em.find(Preset.class,id);if(p==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND);return p;
    }
    public List<Preset> presets(){return em.createQuery("from QuickVoucherPreset order by name,id",Preset.class).getResultList();}
    public record Account(String hash,String label) {}
    public Account account(long id) {
        var rows=em.createQuery("select c.accountNoHash,c.bankName,c.accountNoLast4,u.name from CBCard c,CBMember u where c.id=:id and u.id=c.cardUserId",Object[].class).setParameter("id",id).getResultList();
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);var row=rows.getFirst();
        return new Account((String)row[0],row[3]+" · "+row[1]+" · **** "+row[2]);
    }
    public List<Voucher> request(String requestId){return em.createQuery("from QuickVoucher where requestId=:key",Voucher.class).setParameter("key",requestId).getResultList();}
    public long count(LocalDate from,LocalDate to,String search){return query("select count(v) from QuickVoucher v",Long.class,from,to,search).getSingleResult();}
    public List<Voucher> list(LocalDate from,LocalDate to,String search,int offset){
        return query("from QuickVoucher v",Voucher.class,from,to,search," order by v.voucherDate desc,v.id desc").setFirstResult(offset).setMaxResults(20).getResultList();
    }
    private <T>TypedQuery<T> query(String select,Class<T> type,LocalDate from,LocalDate to,String search,String... suffix) {
        String where=" where 1=1"+(from==null?"":" and v.endDate>=:from")+(to==null?"":" and v.voucherDate<=:to")+(search==null||search.isBlank()?"":" and lower(v.summary) like :search");
        var q=em.createQuery(select+where+String.join("",suffix),type);
        if(from!=null)q.setParameter("from",from);if(to!=null)q.setParameter("to",to);if(search!=null&&!search.isBlank())q.setParameter("search","%"+search.toLowerCase(Locale.ROOT)+"%");
        return q;
    }
    public void save(Object entity){em.persist(entity);}
    public void delete(Object entity){em.remove(entity);}
    public void flush(){em.flush();}
    private static final String GROUP_MONTH="COALESCE(s.year_month,DATE_FORMAT(v.voucher_date,'%Y-%m'))";
    private static final String GROUP_FROM=" FROM quick_voucher v JOIN card c ON c.id=v.account_id JOIN card_user u ON u.id=c.card_user_id LEFT JOIN settlement s ON s.id=v.source_settlement_id ";
    private static final String GROUP_SQL="SELECT MIN(v.account_id),"+GROUP_MONTH+" month_key,COUNT(*),SUM(v.total)"+GROUP_FROM+" WHERE "+GROUP_MONTH+"=:month GROUP BY c.account_no_hash,"+GROUP_MONTH+" HAVING MAX(CONCAT(u.name,' ',c.bank_name,' ',c.account_no_last4) LIKE :search)=1";
    public long groupCount(String month,String search){return ((Number)em.createNativeQuery("SELECT COUNT(*) FROM ("+GROUP_SQL+") groups_count").setParameter("month",month).setParameter("search","%"+search+"%").getSingleResult()).longValue();}
    @SuppressWarnings("unchecked") public List<Object[]> groups(String month,String search,int offset){return em.createNativeQuery(GROUP_SQL+" ORDER BY month_key DESC,MIN(v.account_id)").setParameter("month",month).setParameter("search","%"+search+"%").setFirstResult(offset).setMaxResults(20).getResultList();}
    private String groupWhere(){return " WHERE c.account_no_hash=:hash AND "+GROUP_MONTH+"=:month";}
    public long groupItemCount(long account,String month){return ((Number)em.createNativeQuery("SELECT COUNT(*)"+GROUP_FROM+groupWhere()).setParameter("hash",account(account).hash()).setParameter("month",month).getSingleResult()).longValue();}
    @SuppressWarnings("unchecked") public List<Voucher> groupItems(long account,String month,Integer offset){var q=em.createNativeQuery("SELECT v.*"+GROUP_FROM+groupWhere()+" ORDER BY v.voucher_date,v.id",Voucher.class).setParameter("hash",account(account).hash()).setParameter("month",month);if(offset!=null)q.setFirstResult(offset).setMaxResults(20);return q.getResultList();}
    public Long lockStatement(long id) {
        var statement=em.find(silmu.portal.cbcard.settlement.SettlementEntities.Statement.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(statement==null)throw new ResponseStatusException(HttpStatus.CONFLICT,"qs.changed");return statement.version;
    }
}
