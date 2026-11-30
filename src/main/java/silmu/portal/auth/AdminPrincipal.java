package silmu.portal.auth;

import java.io.Serializable;

public record AdminPrincipal(long id, String loginId, String name) implements Serializable {}
