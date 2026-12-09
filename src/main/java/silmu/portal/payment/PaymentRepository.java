package silmu.portal.payment;

import jakarta.persistence.*;
import java.util.List;
import org.springframework.stereotype.Repository;
import silmu.portal.cbcard.settlement.SettlementEntities.Card;

@Repository
public class PaymentRepository {
    @PersistenceContext private EntityManager em;
    public record Registered(Card card,String name,String unit) {}
    public List<Registered> accounts() {
        return em.createQuery("select c,u.name,b.name from CBCard c,CBMember u,CBUnit b where u.id=c.cardUserId and b.id=u.businessUnitId order by c.id",Object[].class)
            .getResultList().stream().map(r->new Registered((Card)r[0],(String)r[1],(String)r[2])).toList();
    }
    public String author(long actor) {
        return em.createQuery("select a.name from AdminUser a where a.id=:id",String.class).setParameter("id",actor).getSingleResult();
    }
}
