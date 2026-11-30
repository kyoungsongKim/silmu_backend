package silmu.portal.auth;

import java.io.Serializable;

public record CardSession(long userId,long statementId,long authVersion,String tokenHash,Long contractId) implements Serializable {
    public CardSession(long userId,long statementId,long authVersion,String tokenHash){this(userId,statementId,authVersion,tokenHash,null);}
}
