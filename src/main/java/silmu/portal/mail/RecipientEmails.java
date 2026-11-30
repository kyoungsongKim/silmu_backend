package silmu.portal.mail;

import jakarta.mail.internet.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class RecipientEmails {
    private RecipientEmails() {}
    public static String normalizeAdditional(String primary,String input) {
        var emails=new LinkedHashSet<String>();
        for(String part:Objects.toString(input,"").split("[,;\\r\\n]+")) {
            String email=part.trim().toLowerCase(Locale.ROOT);if(email.isEmpty())continue;
            try {
                var address=new InternetAddress(email,true);address.validate();
                if(email.length()>254||address.getPersonal()!=null||!email.equals(address.getAddress()))throw new AddressException();
            }catch(AddressException ex){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"cb.invalidRecipients");}
            if(!email.equalsIgnoreCase(primary))emails.add(email);
        }
        String normalized=String.join(",",emails);
        if(normalized.length()>4000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"cb.invalidRecipients");
        return normalized;
    }
    public static List<String> recipients(String primary,String additional) {
        var result=new ArrayList<String>();result.add(primary);
        String normalized=normalizeAdditional(primary,additional);
        if(!normalized.isEmpty())result.addAll(Arrays.asList(normalized.split(",")));
        return result;
    }
}
