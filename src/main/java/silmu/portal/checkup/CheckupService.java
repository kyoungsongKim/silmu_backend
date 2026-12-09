package silmu.portal.checkup;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silmu.portal.common.AuditService;
import silmu.portal.common.SecretCrypto;

@Service
@Transactional
public class CheckupService {
    private final CheckupRepository repository;
    private final CheckupWorkbook workbook;
    private final SecretCrypto crypto;
    private final ObjectMapper json;
    private final AuditService audit;
    public CheckupService(CheckupRepository repository, CheckupWorkbook workbook, SecretCrypto crypto, ObjectMapper json, AuditService audit) {
        this.repository = repository; this.workbook = workbook; this.crypto = crypto; this.json = json; this.audit = audit;
    }
    public record View(long id, String name, String birthDate, String gender, String phone,
                       String plannedCheckup, String employeeName, String relationship) {}
    @Transactional(readOnly = true)
    public List<View> list() {
        return repository.list().stream().map(row -> {
            try {
                var r = json.readValue(crypto.decrypt(row.details()), CheckupRecipient.class);
                return new View(row.id(), r.name(), r.birthDate(), r.gender(), r.phone(), r.plannedCheckup(), r.employeeName(), r.relationship());
            } catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
        }).toList();
    }
    public int upload(String filename, byte[] content, long actor, String ip) {
        return upload(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getYear(),filename,content,actor,ip);
    }
    public int upload(int year,String filename, byte[] content, long actor, String ip) {
        if(year<1900||year>9999)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"hc.selectionInvalid");
        var entries = workbook.read(filename, content);
        var hashes = new HashSet<String>();
        for (var entry : entries) {
            var r = entry.recipient();
            try {
                String hash = crypto.searchHash(json.writeValueAsString(List.of(r.name(), r.birthDate(), r.gender(), r.employeeName(), r.relationship())));
                if (!hashes.add(hash) || repository.exists(year,hash)) throw new CheckupWorkbook.Invalid("hc.duplicate", entry.row());
                repository.insert(year,hash, crypto.encrypt(json.writeValueAsBytes(r)), actor);
            } catch (DuplicateKeyException ex) { throw new CheckupWorkbook.Invalid("hc.duplicate", entry.row()); }
            catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
        }
        audit.record(actor, "UPLOAD", "checkup_recipient:"+year+":bulk:" + entries.size(), ip);
        return entries.size();
    }
    public byte[] template() { return workbook.template(); }
}
