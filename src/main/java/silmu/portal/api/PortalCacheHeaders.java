package silmu.portal.api;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
@Component
public class PortalCacheHeaders extends OncePerRequestFilter {
    @Override protected void doFilterInternal(HttpServletRequest r,HttpServletResponse s,FilterChain chain)throws IOException,ServletException{if(r.getRequestURI().startsWith("/api/portal/")||r.getRequestURI().startsWith("/api/card/")){s.setHeader("Cache-Control","no-store");s.setHeader("X-Content-Type-Options","nosniff");}chain.doFilter(r,s);}
}
