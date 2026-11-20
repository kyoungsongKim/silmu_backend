package silmu.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Allows the deployment probe to distinguish the new slot from an old healthy slot. */
@Component
public class DeploymentHeaderFilter extends OncePerRequestFilter {
    private final String release;

    public DeploymentHeaderFilter(@Value("${SILMU_RELEASE_VERSION:development}") String release) {
        this.release = release;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        response.setHeader("X-Silmu-Release", release);
        chain.doFilter(request, response);
    }
}
