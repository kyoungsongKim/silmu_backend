package silmu.portal.auth;

import java.io.Serializable;

public record CardSession(long userId,long statementId,long authVersion,String tokenHash,Long contractId,boolean pinVerified) implements Serializable {
    public CardSession(long userId,long statementId,long authVersion,String tokenHash,Long contractId){this(userId,statementId,authVersion,tokenHash,contractId,true);}
    public CardSession(long userId,long statementId,long authVersion,String tokenHash){this(userId,statementId,authVersion,tokenHash,null);}
}
