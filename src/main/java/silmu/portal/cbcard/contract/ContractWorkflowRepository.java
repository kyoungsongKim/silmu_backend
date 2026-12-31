package silmu.portal.cbcard.contract;
import jakarta.persistence.*;
import java.util.*;
import org.springframework.stereotype.Repository;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
@Repository
public class ContractWorkflowRepository {
    @PersistenceContext private EntityManager em;
    private <T>T visible(T value){if(value==null||value instanceof ContractRecord c&&c.deleted||value instanceof ContractTemplate t&&t.deleted)throw new ResponseStatusException(HttpStatus.NOT_FOUND);return value;}
    public <T>T get(Class<T> type,long id){return visible(em.find(type,id));}
    public ContractRecord lock(long id){return visible(em.find(ContractRecord.class,id,LockModeType.PESSIMISTIC_WRITE));}
    public ContractTemplate lockTemplate(long id){return visible(em.find(ContractTemplate.class,id,LockModeType.PESSIMISTIC_WRITE));}
    public <T>T save(T value){em.persist(value);return value;}
    public void flush(){em.flush();}
    public List<ContractTemplate> templates(){return em.createQuery("from ContractTemplate where deleted=false order by name,version desc",ContractTemplate.class).getResultList();}
    public int nextVersion(String name){return em.createQuery("select coalesce(max(t.version),0) from ContractTemplate t where t.name=:name",Integer.class).setParameter("name",name).getSingleResult()+1;}
    public List<ContractRecord> pending(){return em.createQuery("from ContractRecord where deleted=false and status in ('SENT','VIEWED') order by id",ContractRecord.class).getResultList();}
    public List<ContractRecord> history(long user){return em.createQuery("from ContractRecord where deleted=false and cardUserId=:id and status<>'DRAFT' order by contractStart desc,id desc",ContractRecord.class).setParameter("id",user).getResultList();}
    public List<ContractRecord> token(String hash){return em.createQuery("from ContractRecord where deleted=false and tokenHash=:hash",ContractRecord.class).setParameter("hash",hash).getResultList();}
    public ContractSignature signature(long id){return em.createQuery("from ContractSignature where contractId=:id",ContractSignature.class).setParameter("id",id).getResultStream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));}
}
