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
        var row=em.createQuery("select c.accountNoHash,c.bankName,c.accountNoLast4,u.name from CBCard c,CBMember u where c.id=:id and u.id=c.cardUserId",Object[].class).setParameter("id",id).getSingleResult();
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
    public Long lockStatement(long id) {
        var statement=em.find(silmu.portal.cbcard.settlement.SettlementEntities.Statement.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(statement==null)throw new ResponseStatusException(HttpStatus.CONFLICT,"qs.changed");return statement.version;
    }
}
