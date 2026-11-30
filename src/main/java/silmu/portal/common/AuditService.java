package silmu.portal.common;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {
    private final AuditRepository repository;
    public AuditService(AuditRepository repository) { this.repository = repository; }
    @Transactional
    public void record(Long actorId, String action, String target, String ip) {
        repository.insert(actorId, action, target, ip);
    }
    @Transactional
    public void event(String actorType,Long actorId,String action,String target,String ip) {
        repository.event(actorType,actorId,action,target,ip);
    }
}
