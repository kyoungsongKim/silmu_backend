package silmu.portal.api;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import java.io.IOException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import silmu.portal.auth.*;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.cbcard.contract.*;
import org.springframework.web.server.ResponseStatusException;
@RestController @RequestMapping("/api/card")
public class CardApiController {
    private final CardApiTokens tokens;private final CardPinService pins;private final CardStatementService cards;private final StatementService statements;private final MasterService master;private final ContractWorkflowService contracts;private final CardApiScope scopes;
    public CardApiController(CardApiTokens tokens,CardPinService pins,CardStatementService cards,StatementService statements,MasterService master,ContractWorkflowService contracts,CardApiScope scopes){this.tokens=tokens;this.pins=pins;this.cards=cards;this.statements=statements;this.master=master;this.contracts=contracts;this.scopes=scopes;}
    public record Login(String email,String name,String pin,String linkToken){}
    public record Auth(String accessToken,boolean changeRequired,String language,long statementId,Long contractId,boolean account,boolean pinVerified){}
    public record Link(String linkToken){}
    public record Pin(String pin){}
    public record CardContract(long id,String status,int year,Long version){}
    @GetMapping("/spending") public List<CardStatementService.Usage> spending(HttpServletRequest r){var s=access(r);if(s.contractId()!=null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);return cards.spending(s);}
    private Auth auth(CardSession s,String read){var t=pins.accountTicket(s.userId());return new Auth(tokens.issue(s,read),false,t.language(),s.statementId(),s.contractId(),s.tokenHash().isEmpty(),s.pinVerified());}
    private CardSession access(HttpServletRequest r){return tokens.verify(r.getHeader("Authorization")).session();}
    private void statementScope(CardSession s,long id){if(s.contractId()!=null||(!s.tokenHash().isEmpty()&&s.statementId()!=id))throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    @PostMapping("/login") public Auth login(@RequestBody Login f,HttpServletRequest r){CardSession s=f.linkToken()!=null&&!f.linkToken().isBlank()?pins.authenticate(f.linkToken(),f.pin(),r.getRemoteAddr()):pins.authenticateAccount(f.email(),f.name(),f.pin(),r.getRemoteAddr());if(s==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"st.pinFailed");return auth(s,null);}
    @PostMapping("/link") public Auth link(@RequestBody Link f,HttpServletRequest r){return auth(pins.openLink(f.linkToken(),r.getRemoteAddr()),null);}
    @PostMapping("/pin") public Auth pin(@RequestBody Pin f,HttpServletRequest r){var s=tokens.verify(r.getHeader("Authorization")).session();return auth(pins.change(s,f.pin(),r.getRemoteAddr()),null);}
    @GetMapping("/statements") public List<SettlementViews.StatementView> statements(HttpServletRequest r){var s=access(r);if(s.contractId()!=null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);return statements.history(s.userId()).stream().filter(item->s.tokenHash().isEmpty()||item.id()==s.statementId()).toList();}
    @PostMapping("/statements/{id}/open") public Auth open(@PathVariable long id,HttpServletRequest r){var s=access(r);statementScope(s,id);cards.detail(s,id,r.getRemoteAddr());return auth(new CardSession(s.userId(),id,s.authVersion(),s.tokenHash(),null,s.pinVerified()),null);}
    @GetMapping("/statements/{id}") public SettlementViews.Detail statement(@PathVariable long id,HttpServletRequest r){var s=access(r);statementScope(s,id);return cards.detail(s,id,r.getRemoteAddr());}
    @GetMapping("/categories") public List<SettlementViews.CategoryView> categories(HttpServletRequest r){var s=access(r);if(s.contractId()!=null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);return master.categories(true);}
    @PutMapping("/lines/{id}") public PortalAdminController.Version line(@PathVariable long id,@Valid @RequestBody SettlementForms.LineForm f,HttpServletRequest r){var s=access(r);if(s.contractId()!=null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);return new PortalAdminController.Version(cards.saveLine(s,id,f,r.getRemoteAddr()));}
    @PostMapping("/draft") public PortalAdminController.Version draft(@Valid @RequestBody SettlementForms.StatementForm f,HttpServletRequest r){var s=access(r);if(s.contractId()!=null||s.statementId()==0)throw new ResponseStatusException(HttpStatus.FORBIDDEN);return new PortalAdminController.Version(cards.draft(s,f,r.getRemoteAddr()));}
    @PostMapping("/submit") public void submit(@Valid @RequestBody SettlementForms.StatementForm f,HttpServletRequest r){var s=access(r);if(s.contractId()!=null||s.statementId()==0)throw new ResponseStatusException(HttpStatus.FORBIDDEN);cards.submit(s,f,r.getRemoteAddr());}
    @PostMapping("/points-usage") public void pointsUsage(@Valid @RequestBody SettlementForms.PointsUsageForm f,HttpServletRequest r){var s=access(r);if(s.contractId()!=null||s.statementId()==0)throw new ResponseStatusException(HttpStatus.FORBIDDEN);cards.pointsUsage(s,f,r.getRemoteAddr());}
    @PostMapping("/lines/{id}/attachments") public void attach(@PathVariable long id,@RequestParam MultipartFile file,HttpServletRequest r)throws IOException{var s=access(r);if(s.contractId()!=null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);cards.attach(s,id,file.getOriginalFilename(),file.getBytes(),r.getRemoteAddr());}
    @DeleteMapping("/attachments/{id}") public void deleteAttachment(@PathVariable long id,HttpServletRequest r){var s=access(r);if(s.contractId()!=null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);cards.removeFile(s,id,r.getRemoteAddr());}
    @GetMapping("/attachments/{id}") public ResponseEntity<byte[]> attachment(@PathVariable long id,HttpServletRequest r){var s=access(r);if(s.contractId()!=null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);scopes.attachment(s,id);var f=cards.userFile(s,id,r.getRemoteAddr());return PortalAdminController.file(f.content(),f.name(),"application/octet-stream");}
    @GetMapping("/contracts") public List<CardContract> contracts(HttpServletRequest r){var s=access(r);return contracts.history(s.userId()).stream().filter(c->s.tokenHash().isEmpty()||Objects.equals(s.contractId(),c.getId())).map(c->new CardContract(c.getId(),c.getStatus(),c.year(),c.getVersion())).toList();}
    @GetMapping("/contract") public PortalContractController.ContractView contract(HttpServletRequest r){var s=access(r);var c=contracts.view(s,r.getRemoteAddr());var snapshot=contracts.snapshot(c);return new PortalContractController.ContractView(c.getId(),c.getStatus(),c.getVersion(),snapshot,contracts.hash(c),contracts.seal(snapshot),contracts.marks(c));}
    @PostMapping("/contract/read") public Auth read(HttpServletRequest r){var s=access(r);var c=contracts.accessible(s);return auth(s,contracts.hash(c));}
    @PutMapping("/contract/choices") public PortalContractController.ContractView choices(@Valid @RequestBody ContractForms.Choices form,HttpServletRequest r){var s=access(r);contracts.choices(s,form,r.getRemoteAddr());var c=contracts.accessible(s);var snapshot=contracts.snapshot(c);return new PortalContractController.ContractView(c.getId(),c.getStatus(),c.getVersion(),snapshot,contracts.hash(c),contracts.seal(snapshot),contracts.marks(c));}
    @PostMapping("/contract/sign-roles") public void signRoles(@Valid @RequestBody ContractForms.RoleSignForm f,HttpServletRequest r){var access=tokens.verify(r.getHeader("Authorization"));contracts.sign(access.session(),f.form(),Objects.equals(access.readHash(),f.documentHash()),r.getRemoteAddr(),r.getHeader("User-Agent"));}
    @PostMapping("/contract/sign") public void sign(@Valid @RequestBody ContractForms.SignForm f,HttpServletRequest r){var access=tokens.verify(r.getHeader("Authorization"));contracts.sign(access.session(),f,Objects.equals(access.readHash(),f.documentHash()),r.getRemoteAddr(),r.getHeader("User-Agent"));}
    @PostMapping("/contract/reject") public void reject(@Valid @RequestBody PortalAdminController.Reason f,HttpServletRequest r){contracts.reject(access(r),f.reason(),r.getRemoteAddr());}
    @GetMapping("/contracts/{id}/pdf") public ResponseEntity<byte[]> pdf(@PathVariable long id,HttpServletRequest r){var s=access(r);if(!s.tokenHash().isEmpty()&&!Objects.equals(s.contractId(),id))throw new ResponseStatusException(HttpStatus.FORBIDDEN);return PortalAdminController.file(contracts.ownPdf(s.userId(),id,r.getRemoteAddr()),"contract-"+id+".pdf","application/pdf");}
}
