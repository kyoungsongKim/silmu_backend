package silmu.portal.cbcard.contract;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validator;
import java.io.IOException;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.cbcard.settlement.risk.RiskRow;

@Service
public class ContractSheetService {
    private final ObjectMapper json;private final Validator validator;
    public ContractSheetService(ObjectMapper json,Validator validator){this.json=json;this.validator=validator;}
    public ContractSheet.Config defaults(){
        try(var stream=new ClassPathResource("contract/casbank-2026.json").getInputStream()){
            return json.readValue(stream,ContractSheet.Config.class);
        }catch(IOException e){throw new IllegalStateException(e);}
    }
    public ContractSheet.Config parse(String source){
        ContractSheet.Config config;
        try{config=json.readValue(source,ContractSheet.Config.class);}catch(IOException e){throw invalid();}
        if(config==null||!validator.validate(config).isEmpty()||!config.contents().keySet().equals(ContractSheet.CONTENT_KEYS))throw invalid();
        var grades=new HashSet<String>();
        for(var fee:config.fees())if(!grades.add(fee.grade())||(!fee.grade().equals("F")&&(fee.one()==null||fee.two()==null)))throw invalid();
        return config;
    }
    public String write(ContractSheet.Config config){try{return json.writeValueAsString(config);}catch(IOException e){throw new IllegalStateException(e);}}
    public ContractSheet.Quote quote(ContractSheet.Config config,RiskRow risk,int year,int product){
        var fee=config.fees().stream().filter(f->f.grade().equals(risk.grade())).findFirst().orElse(null);
        return new ContractSheet.Quote(risk.userId(),risk.name(),year,risk.grade(),risk.paymentCount(),risk.missingCount(),
            fee==null?null:fee.discount(),fee==null?null:fee.one(),fee==null?null:fee.two(),fee==null?null:product==1?fee.one():fee.two());
    }
    private ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"cs.invalid");}
}
