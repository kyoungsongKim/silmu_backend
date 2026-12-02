package silmu.portal.cbcard.settlement;

import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import static silmu.portal.cbcard.settlement.SettlementViews.*;
import static silmu.portal.cbcard.settlement.MasterService.bad;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import silmu.portal.common.*;
import silmu.portal.system.SettingRepository;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class TransactionImportService {
    private final SettlementRepository db;private final SecretCrypto crypto;private final PrivateFiles files;
    private final ObjectMapper json;private final AuditService audit;private final Clock clock;
    private final SettingRepository settings;
    public TransactionImportService(SettlementRepository db,SecretCrypto crypto,PrivateFiles files,ObjectMapper json,AuditService audit,Clock clock,SettingRepository settings) {
        this.db=db;this.crypto=crypto;this.files=files;this.json=json;this.audit=audit;this.clock=clock;this.settings=settings;
    }
    public UploadPreview preview(long mappingId,String month,String filename,byte[] bytes) {
        return preview(mappingId,month,filename,bytes,null);
    }
    public record BankMonth(String month,long withdrawals,long deposits) {}
    @Transactional(readOnly=true)
    public List<BankMonth> bankMonths(String filename,byte[] bytes) throws IOException {
        if(bytes.length==0||bytes.length>20*1024*1024)bad("cb.invalidFile");
        var grouped=new TreeMap<String,long[]>(Comparator.reverseOrder());
        for(var entry:BankGridFormat.parse(readTable(filename,bytes))) {
            var counts=grouped.computeIfAbsent(YearMonth.from(entry.timestamp()).toString(),key->new long[2]);
            if(entry.withdrawal().signum()>0)counts[0]++;
            if(entry.deposit().signum()>0)counts[1]++;
        }
        return grouped.entrySet().stream().map(e->new BankMonth(e.getKey(),e.getValue()[0],e.getValue()[1])).toList();
    }
    public UploadPreview preview(long mappingId,String month,String filename,byte[] bytes,String fileAccount) {
        return preview(mappingId,month,filename,bytes,fileAccount,null);
    }
    public UploadPreview preview(long mappingId,String month,String filename,byte[] bytes,String fileAccount,String depositMode) {
        return preview(mappingId,month,filename,bytes,fileAccount,depositMode,null);
    }
    public UploadPreview preview(long mappingId,String month,String filename,byte[] bytes,String fileAccount,String depositMode,Long selectedAccountId) {
        try { YearMonth.parse(month); }catch(Exception ex){bad("cb.invalid");}
        if(bytes.length==0||bytes.length>20*1024*1024)bad("cb.invalidFile");
        String suppliedAccount=fileAccount==null||fileAccount.isBlank()?null:accountDigits(fileAccount);
        var mapping=db.get(Mapping.class,mappingId);
        boolean bank=mapping.columnMap.contains(BankGridFormat.CODE);
        if(bank&&suppliedAccount==null)bad("cb.bankAccountRequired");
        if(bank&&!Set.of("WITHDRAWALS","NET").contains(Objects.toString(depositMode,"")))bad("cb.bankDepositMode");
        String hash=SecretCrypto.digest(bytes);
        if(suppliedAccount!=null)hash=SecretCrypto.digest(hash+"|account:"+crypto.searchHash(suppliedAccount));
        if(bank)hash=SecretCrypto.digest(hash+"|bank:"+month+"|"+depositMode);
        try {
            Map<String,String> columns=json.readValue(mapping.columnMap,new TypeReference<>(){});
            var table=readTable(filename,bytes);int header=mapping.headerRow-1;
            int otherMonths=0,excludedDeposits=0;
            if(bank) {
                var entries=BankGridFormat.parse(table);
                table=new ArrayList<>();table.add(List.of("date","merchant","amount","approval"));
                for(var entry:entries) {
                    if(!YearMonth.from(entry.timestamp()).toString().equals(month)){otherMonths++;continue;}
                    if(entry.deposit().signum()>0&&depositMode.equals("WITHDRAWALS")){excludedDeposits++;continue;}
                    var amount=entry.withdrawal().subtract(entry.deposit());
                    if(amount.signum()==0)continue;
                    table.add(List.of(entry.timestamp().toLocalDate().toString(),entry.merchant(),amount.toPlainString(),entry.reference()));
                }
                columns=Map.of("date","date","merchant","merchant","amount","amount","approval","approval","dateFormat","uuuu-MM-dd");
                header=0;
                if(table.size()==1)bad("cb.bankNoTransactions");
            }
            if(header>=table.size())bad("cb.mappingInvalid");
            var headings=table.get(header);Map<String,Integer> indexes=new HashMap<>();
            for(String key:List.of("date","merchant","amount","approval","card","account")) {
                String name=columns.getOrDefault(key,"");
                if(!name.isBlank()) {
                    int index=headings.indexOf(name);
                    if(index<0&&("card".equals(key)||"account".equals(key)&&suppliedAccount!=null))continue;
                    if(index<0||headings.lastIndexOf(name)!=index)bad("cb.mappingInvalid");
                    indexes.put(key,index);
                }
            }
            List<ParsedRow> rows=new ArrayList<>();Set<String> seen=new HashSet<>();int duplicates=0;
            for(int i=header+1;i<table.size();i++) {
                var row=table.get(i);if(row.stream().allMatch(String::isBlank))continue;
                LocalDate date=LocalDate.parse(value(row,indexes,"date"),DateTimeFormatter.ofPattern(columns.get("dateFormat")));
                if(!YearMonth.from(date).toString().equals(month))bad("cb.wrongMonth");
                String merchant=value(row,indexes,"merchant"),approval=value(row,indexes,"approval");
                if(merchant.isBlank()||merchant.length()>255||approval.isBlank()||approval.length()>100)bad("cb.mappingInvalid");
                var amount=new BigDecimal(value(row,indexes,"amount").replace(",","").replace("₩","").trim()).setScale(0,RoundingMode.UNNECESSARY);
                if(amount.precision()>15)bad("cb.mappingInvalid");
                String card=value(row,indexes,"card"),account=value(row,indexes,"account");
                String rowAccount=account.isBlank()?null:accountDigits(account);
                if(suppliedAccount!=null&&rowAccount!=null&&!suppliedAccount.equals(rowAccount))bad("cb.accountMismatch");
                String effectiveAccount=suppliedAccount!=null?suppliedAccount:rowAccount;
                String accountHash=effectiveAccount==null?null:crypto.searchHash(effectiveAccount);
                // Masked or missing card numbers do not prevent matching an account statement.
                String cardDigits=card.matches("[0-9 -]+")?card.replaceAll("[ -]",""):"";
                if(!card.isBlank()&&cardDigits.length()!=16&&accountHash==null)bad("cb.mappingInvalid");
                String cardHash=cardDigits.length()==16?crypto.searchHash(cardDigits):null;
                if(cardHash==null&&accountHash==null)bad("cb.mappingInvalid");
                String dedup=SecretCrypto.digest((accountHash!=null?accountHash:cardHash)+"|"+date+"|"+approval+"|"+merchant+"|"+amount);
                Long matched=match(cardHash,accountHash,selectedAccountId);
                String memberName=matched==null?null:db.get(Member.class,db.get(Card.class,matched).cardUserId).name;
                var parsed=new ParsedRow(date,merchant,amount,approval,cardHash,accountHash,matched,dedup,
                    effectiveAccount==null?null:effectiveAccount.substring(effectiveAccount.length()-4),memberName);
                if(!seen.add(dedup))bad("cb.duplicate");
                if(duplicate(parsed)){duplicates++;continue;}
                rows.add(parsed);
            }
            if(rows.isEmpty())bad(duplicates>0?"cb.duplicate":"cb.invalidFile");
            if(!db.query(Upload.class,"from CBUpload where fileHash=:hash","hash",hash).isEmpty())
                hash=SecretCrypto.digest(hash+"|remaining:"+rows.stream().map(ParsedRow::dedup).sorted().collect(java.util.stream.Collectors.joining("|")));
            return new UploadPreview(UUID.randomUUID().toString(),mappingId,month,files.store(bytes),hash,rows,otherMonths,excludedDeposits,selectedAccountId,Set.of(),duplicates);
        }catch(org.springframework.web.server.ResponseStatusException ex){throw ex;}
        catch(Exception ex){bad("cb.mappingInvalid");return null;}
    }
    public UploadPreview changeRows(UploadPreview preview,List<String> rowKeys,boolean restore) {
        if(rowKeys==null||rowKeys.isEmpty())bad("cb.selectPreviewRows");
        var selected=new HashSet<>(rowKeys);
        var eligible=(restore?preview.removedRows():preview.rows()).stream().map(ParsedRow::dedup).collect(java.util.stream.Collectors.toSet());
        if(!eligible.containsAll(selected))bad("cb.invalid");
        var removed=new HashSet<>(preview.removedKeys());
        if(restore)removed.removeAll(selected);else removed.addAll(selected);
        return new UploadPreview(UUID.randomUUID().toString(),preview.mappingId(),preview.month(),preview.filePath(),
                preview.hash(),preview.allRows(),preview.otherMonths(),preview.excludedDeposits(),preview.selectedAccountId(),removed,preview.duplicateRows());
    }
    public long confirm(UploadPreview preview,long actor,String ip) {
        if(preview.rows().isEmpty())bad("cb.emptyPreview");
        settings.lock("settlement.issue_day").orElseThrow();
        db.get(Mapping.class,preview.mappingId());
        for(var row:preview.rows()) {
            if(duplicate(row))bad("cb.duplicate");
            match(row.cardHash(),row.accountHash(),preview.selectedAccountId());
        }
        var upload=new Upload();upload.yearMonth=preview.month();upload.mappingId=preview.mappingId();
        upload.filePath=preview.filePath();upload.fileHash=preview.hash();upload.rowCount=preview.rows().size();upload.uploadedBy=actor;upload.uploadedAt=LocalDateTime.now(clock);
        db.save(upload);
        for(var row:preview.rows()) {
            var tx=new Tx();tx.uploadId=upload.id;tx.cardId=match(row.cardHash(),row.accountHash(),preview.selectedAccountId());tx.txDate=row.date();
            tx.merchant=row.merchant();tx.amount=row.amount();tx.approvalNo=row.approval();tx.dedupHash=row.dedup();
            tx.cardNoHash=row.cardHash();tx.accountNoHash=row.accountHash();tx.raw="{}";db.save(tx);
        }
        audit.record(actor,"UPLOAD","tx_upload:"+upload.id,ip);db.flush();return upload.id;
    }
    public int rematch(long actor,String ip) {
        settings.lock("settlement.issue_day").orElseThrow();
        int count=0;for(var tx:db.query(Tx.class,"from CBTransaction where cardId is null")) {
            Long match=match(tx.cardNoHash,tx.accountNoHash);
            if(match!=null){
                tx.cardId=match;count++;
            }
        }
        audit.record(actor,"EDIT","transaction:rematch",ip);return count;
    }
    public record Unmatched(long id,LocalDate date,String merchant,BigDecimal amount) {}
    public List<Unmatched> unmatched() {
        return db.query(Tx.class,"from CBTransaction where cardId is null order by id desc").stream()
            .map(t->new Unmatched(t.id,t.txDate,t.merchant,t.amount)).toList();
    }
    private Long match(String cardHash,String accountHash,Long selectedAccountId) {
        if(selectedAccountId==null)return match(cardHash,accountHash);
        var card=db.get(Card.class,selectedAccountId);
        if(!"ACTIVE".equals(card.status)||!"ACTIVE".equals(db.get(Member.class,card.cardUserId).status)
                ||accountHash==null||!Objects.equals(card.accountNoHash,accountHash))bad("cb.uploadAccountUnavailable");
        return card.id;
    }
    private Long match(String cardHash,String accountHash) {
        String field=accountHash!=null?"accountNoHash":"cardNoHash";
        List<Card> candidates=db.query(Card.class,"from CBCard c where c."+field+"=:hash and c.status='ACTIVE' and exists (select m.id from CBMember m where m.id=c.cardUserId and m.status='ACTIVE') order by c.id",
            "hash",accountHash!=null?accountHash:cardHash);
        if(candidates.isEmpty()||candidates.stream().map(c->c.cardUserId).distinct().count()!=1)return null;
        return candidates.stream().filter(c->Objects.equals(c.cardNoHash,cardHash)).findFirst().orElse(candidates.getFirst()).id;
    }
    private String accountDigits(String account) {
        String digits=MasterService.digits(account);
        if(digits.length()<4||digits.length()>30)bad("cb.mappingInvalid");
        return digits;
    }
    private boolean duplicate(ParsedRow row) {
        String legacy=SecretCrypto.digest((row.cardHash()!=null?row.cardHash():row.accountHash())+"|"+row.date()+"|"+row.approval()+"|"+row.merchant()+"|"+row.amount());
        return !db.query(Tx.class,"from CBTransaction where dedupHash in (:hash,:legacy) or (accountNoHash=:account and txDate=:date and approvalNo=:approval and merchant=:merchant and amount=:amount)",
            "hash",row.dedup(),"legacy",legacy,"account",row.accountHash(),"date",row.date(),"approval",row.approval(),"merchant",row.merchant(),"amount",row.amount()).isEmpty();
    }
    private String value(List<String> row,Map<String,Integer> indexes,String key) {
        Integer index=indexes.get(key);return index==null||index>=row.size()?"":row.get(index).trim();
    }
    public static List<List<String>> readTable(String name,byte[] bytes) throws IOException {
        if(name!=null&&name.toLowerCase(Locale.ROOT).endsWith(".csv"))return csv(new String(bytes,StandardCharsets.UTF_8).replaceFirst("^\uFEFF",""));
        if(name==null||!name.toLowerCase(Locale.ROOT).matches(".*\\.xlsx?"))bad("cb.invalidFile");
        List<List<String>> result=new ArrayList<>();
        try(var workbook=WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            var sheet=workbook.getSheetAt(0);if(sheet.getLastRowNum()>10000)bad("cb.invalidFile");
            var format=new DataFormatter(Locale.ROOT);format.setUseCachedValuesForFormulaCells(true);
            for(int i=0;i<=sheet.getLastRowNum();i++) {
                var row=sheet.getRow(i);List<String> values=new ArrayList<>();
                if(row!=null)for(int j=0;j<row.getLastCellNum();j++) {
                    var cell=row.getCell(j);
                    if(cell!=null&&cell.getCellType()==CellType.NUMERIC&&DateUtil.isCellDateFormatted(cell)) {
                        var date=cell.getLocalDateTimeCellValue();
                        values.add(date.toLocalTime().equals(LocalTime.MIDNIGHT)?date.toLocalDate().toString():date.toString());
                    }
                    else values.add(cell==null?"":format.formatCellValue(cell));
                }
                result.add(values);
            }
        }return result;
    }
    private static List<List<String>> csv(String text) {
        List<List<String>> rows=new ArrayList<>();List<String> row=new ArrayList<>();StringBuilder field=new StringBuilder();boolean quoted=false;
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);
            if(c=='"') {
                if(quoted&&i+1<text.length()&&text.charAt(i+1)=='"'){field.append('"');i++;}else quoted=!quoted;
            }else if(!quoted&&(c==','||c=='\n')) {
                row.add(field.toString().replaceAll("\r$",""));field.setLength(0);
                if(c=='\n'){rows.add(row);row=new ArrayList<>();}
            }else field.append(c);
        }
        if(quoted)bad("cb.invalidFile");
        if(field.length()>0||!row.isEmpty()){row.add(field.toString().replaceAll("\r$",""));rows.add(row);}
        if(rows.size()>10001)bad("cb.invalidFile");return rows;
    }
}
