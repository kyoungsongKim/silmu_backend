package silmu.portal.cbcard.settlement;

import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silmu.portal.common.AuditService;

@Service @Transactional
public class PointLimitService {
    private final PointLimitRepository repository;private final AuditService audit;
    public PointLimitService(PointLimitRepository repository,AuditService audit){this.repository=repository;this.audit=audit;}
    @Transactional(readOnly=true) public PointLimitModels.Limits current(){return repository.read(false);}
    public void save(PointLimitModels.Limits input,long actor,String ip){
        if(input.onePercent()==null||input.twoPercent()==null||input.version()==null||input.version()<0
            ||input.onePercent()<0||input.twoPercent()<0||input.onePercent()>999999999999999L||input.twoPercent()>999999999999999L)
            MasterService.bad("cb.invalid");
        var current=repository.read(true);
        if(!Objects.equals(current.version(),input.version()))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"pl.changed");
        repository.save(new PointLimitModels.Limits(input.onePercent(),input.twoPercent(),current.version()+1));
        audit.record(actor,"POINTS_LIMIT","setting:points.accrual_limits:"+(current.version()+1),ip);
    }
}
