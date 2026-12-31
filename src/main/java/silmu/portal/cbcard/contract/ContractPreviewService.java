package silmu.portal.cbcard.contract;

import java.time.*;
import java.util.*;
import silmu.portal.common.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service @Transactional
public class ContractPreviewService {
    public record Document(long id,int year,LocalDate start,LocalDate end,LocalDateTime signedAt,boolean hasPdf) {}
    public record History(long userId,String name,List<Integer> years,Integer year,List<Document> documents,Document selected) {}
    private final ContractReadRepository repository;private final PrivateFiles files;private final AuditService audit;
    public ContractPreviewService(ContractReadRepository repository,PrivateFiles files,AuditService audit) {
        this.repository=repository;this.files=files;this.audit=audit;
    }
    @Transactional(readOnly=true)
    public List<ContractListRow> list(){return repository.listRows();}
    public History history(long userId,Integer year,Long contractId,long actor,String ip) {
        if(!repository.existsByCardUserId(userId))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String name=repository.memberName(userId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        var signed=repository.findByCardUserIdAndStatusAndDeletedFalseOrderByContractStartDescIdDesc(userId,"SIGNED").stream()
            .toList();
        var years=signed.stream().map(ContractRecord::year).distinct().sorted(Comparator.reverseOrder()).toList();
        Integer selectedYear=year==null?(years.isEmpty()?null:years.getFirst()):year;
        if(year!=null&&!years.contains(year))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var documents=signed.stream().filter(c->Objects.equals(c.year(),selectedYear))
            .map(c->new Document(c.getId(),c.year(),c.getContractStart(),c.getContractEnd(),c.getSignedAt(),
                repository.pdfPath(c.getId()).filter(p->!p.isBlank()).isPresent())).toList();
        Document selected=contractId==null?(documents.isEmpty()?null:documents.getFirst()):
            documents.stream().filter(c->c.id()==contractId).findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        audit.record(actor,"VIEW","contract:history:member:"+userId,ip);
        return new History(userId,name,years,selectedYear,documents,selected);
    }
    public byte[] pdf(long userId,long contractId,long actor,String ip) {
        var contract=repository.findById(contractId).filter(c->!c.isDeleted()&&c.getCardUserId()==userId&&"SIGNED".equals(c.getStatus()))
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        String path=repository.pdfPath(contract.getId()).filter(p->!p.isBlank())
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        byte[] content=files.read(path);
        if(content.length<5||content[0]!='%'||content[1]!='P'||content[2]!='D'||content[3]!='F'||content[4]!='-')
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        audit.record(actor,"VIEW","contract:signed-pdf:"+contractId,ip);
        return content;
    }
}
