package silmu.portal.cbcard.settlement;

import jakarta.persistence.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class SettlementRepository {
    @PersistenceContext private EntityManager em;
    public <T> T get(Class<T> type, long id) {
        T value = em.find(type,id); if (value == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return value;
    }
    public <T> T lock(Class<T> type, long id) {
        T value = em.find(type,id,LockModeType.PESSIMISTIC_WRITE);
        if (value == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND); return value;
    }
    public <T> T save(T value) { em.persist(value); return value; }
    public void remove(Object value) { em.remove(value); }
    public void flush() { em.flush(); }
    public void refresh(Object entity) { em.refresh(entity,LockModeType.PESSIMISTIC_WRITE); }
    public void increment(Object entity) { em.lock(entity,LockModeType.PESSIMISTIC_FORCE_INCREMENT); }
    public <T> List<T> query(Class<T> type, String jpql, Object... params) {
        var query=em.createQuery(jpql,type);
        for(int i=0;i<params.length;i+=2) query.setParameter((String)params[i],params[i+1]);
        return query.getResultList();
    }
    public int update(String jpql, Object... params) {
        var query=em.createQuery(jpql);
        for(int i=0;i<params.length;i+=2) query.setParameter((String)params[i],params[i+1]);
        return query.executeUpdate();
    }
}
