package silmu.portal.voucher;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

@Repository
public class SettlementVoucherRepository {
    public record Source(long statementId,long version,String sourceKey,LocalDate date,BigDecimal amount,
        String merchant,String accountCode,String accountName,String name,String unit,String status,String content,String accountCodeSeries) {
        @com.fasterxml.jackson.annotation.JsonProperty public String key(){return statementId+":"+sourceKey;}
        @com.fasterxml.jackson.annotation.JsonProperty public BigDecimal displayAmount(){return amount.abs();}
        @com.fasterxml.jackson.annotation.JsonProperty public String direction(){return amount.signum()<0?"DEPOSIT":"WITHDRAWAL";}
        @com.fasterxml.jackson.annotation.JsonProperty public String memo(){return memo(accountName);}
        public String memo(String accountName){return java.util.stream.Stream.of(unit,accountName,"("+name.trim()+")")
            .filter(v->v!=null&&!v.isBlank()).map(String::trim).collect(java.util.stream.Collectors.joining(" "));}
    }
    private final NamedParameterJdbcTemplate jdbc;
    public SettlementVoucherRepository(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}
    private static final String SQL="""
        SELECT s.id statement_id,s.version,CONCAT('LINE:',l.id) source_key,t.tx_date,
          COALESCE(l.adjusted_amount,t.amount) amount,t.merchant,c.account_code,c.name_ko account_name,
          u.name,b.name unit,s.status,l.content,u.account_code_series
        FROM settlement s JOIN settlement_line l ON l.settlement_id=s.id
        JOIN `transaction` t ON t.id=l.transaction_id JOIN card ca ON ca.id=t.card_id AND ca.card_user_id=s.card_user_id
        JOIN card_user u ON u.id=s.card_user_id JOIN business_unit b ON b.id=u.business_unit_id
        LEFT JOIN expense_category c ON c.id=l.category_id
        WHERE s.`year_month`=:month AND ca.account_no_hash=:hash AND COALESCE(l.adjusted_amount,t.amount)<>0
          AND NOT EXISTS (SELECT 1 FROM quick_voucher v WHERE v.source_settlement_id=s.id AND v.source_key=CONCAT('LINE:',l.id))
          AND (:includeExcluded=TRUE OR NOT EXISTS (SELECT 1 FROM voucher_source_exclusion e WHERE e.settlement_id=s.id AND e.source_key=CONCAT('LINE:',l.id)))
        UNION ALL
        SELECT s.id,s.version,'FEE',LAST_DAY(CONCAT(s.`year_month`,'-01')),s.sms_fee_cas,
          c.name_ko,c.account_code,c.name_ko,u.name,b.name,s.status,'' content,u.account_code_series
        FROM settlement s
        JOIN settlement_line l ON l.id=(SELECT MIN(first_line.id) FROM settlement_line first_line WHERE first_line.settlement_id=s.id)
        JOIN `transaction` t ON t.id=l.transaction_id JOIN card ca ON ca.id=t.card_id AND ca.card_user_id=s.card_user_id
        JOIN card_user u ON u.id=s.card_user_id JOIN business_unit b ON b.id=u.business_unit_id
        JOIN expense_category c ON c.id=(SELECT MIN(sms.id) FROM expense_category sms WHERE sms.name_ko='SMS 알림서비스 이용비')
        WHERE s.`year_month`=:month AND ca.account_no_hash=:hash AND s.sms_fee_cas>0
          AND NOT EXISTS (SELECT 1 FROM quick_voucher v WHERE v.source_settlement_id=s.id AND v.source_key='FEE')
          AND (:includeExcluded=TRUE OR NOT EXISTS (SELECT 1 FROM voucher_source_exclusion e WHERE e.settlement_id=s.id AND e.source_key='FEE'))
        """;
    private final RowMapper<Source> mapper=(rs,n)->{
        String merchant=rs.getString("merchant"),content=Objects.toString(rs.getString("content"),"");
        String series=rs.getString("account_code_series");
        boolean supplies=VoucherAccountRules.supplies(merchant,content);
        return new Source(rs.getLong("statement_id"),rs.getLong("version"),rs.getString("source_key"),
            rs.getObject("tx_date",LocalDate.class),rs.getBigDecimal("amount"),merchant,
            VoucherAccountRules.code(supplies?"830":rs.getString("account_code"),series),
            supplies?"소모품":Objects.toString(rs.getString("account_name"),""),
            rs.getString("name"),rs.getString("unit"),rs.getString("status"),content,series);
    };
    private MapSqlParameterSource params(String hash,String month){return new MapSqlParameterSource("hash",hash).addValue("month",month).addValue("includeExcluded",false);}
    public long count(String hash,String month){return jdbc.queryForObject("SELECT COUNT(*) FROM ("+SQL+") source",params(hash,month),Long.class);}
    public List<Source> page(String hash,String month,int page){
        return jdbc.query("SELECT * FROM ("+SQL+") source ORDER BY tx_date,statement_id,source_key LIMIT 100 OFFSET :offset",params(hash,month).addValue("offset",page*100),mapper);
    }
    public List<Source> selected(String hash,String month,List<String> keys){
        return selected(hash,month,keys,false);
    }
    public List<Source> selected(String hash,String month,List<String> keys,boolean includeExcluded){
        return jdbc.query("SELECT * FROM ("+SQL+") source WHERE CONCAT(statement_id,':',source_key) IN (:keys)",params(hash,month).addValue("keys",keys).addValue("includeExcluded",includeExcluded),mapper);
    }
    public int exclude(Source row,long actor,boolean restore){
        var params=new MapSqlParameterSource("statement",row.statementId()).addValue("key",row.sourceKey()).addValue("actor",actor);
        return restore
            ?jdbc.update("DELETE FROM voucher_source_exclusion WHERE settlement_id=:statement AND source_key=:key",params)
            :jdbc.update("INSERT INTO voucher_source_exclusion(settlement_id,source_key,excluded_by) VALUES (:statement,:key,:actor)",params);
    }
}
