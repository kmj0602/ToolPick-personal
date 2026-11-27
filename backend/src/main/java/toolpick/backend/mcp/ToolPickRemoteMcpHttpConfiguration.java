package toolpick.backend.mcp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;

@Configuration(proxyBeanMethods = false)
@Profile("deploy")
@ConditionalOnProperty(name = "spring.ai.mcp.server.enabled", havingValue = "true")
class ToolPickRemoteMcpHttpConfiguration {
    private static final String BEARER_PREFIX = "Bearer ";
    private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{32,128}");

    @Bean
    FilterRegistrationBean<Filter> remoteMcpAccessFilter(
        @Value("${spring.ai.mcp.server.stateless.mcp-endpoint}") String endpoint,
        @Value("${TOOLPICK_REMOTE_MCP_TOKEN:}") String token
    ) {
        boolean configured = TOKEN_FORMAT.matcher(token).matches();
        byte[] expected = token.getBytes(StandardCharsets.US_ASCII);
        var registration = new FilterRegistrationBean<Filter>((request, response, chain) -> {
            var httpRequest = (HttpServletRequest) request;
            var httpResponse = (HttpServletResponse) response;
            httpResponse.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            if (httpRequest.getHeader(HttpHeaders.ORIGIN) != null) {
                // 원격 MCP는 네이티브 클라이언트나 Inspector 프록시에서 연결합니다.
                httpResponse.setStatus(HttpServletResponse.SC_FORBIDDEN);
                return;
            }
            if (!configured) {
                httpResponse.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                return;
            }
            String authorization = httpRequest.getHeader(HttpHeaders.AUTHORIZATION);
            if (authorization == null || !authorization.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())
                || !MessageDigest.isEqual(expected,
                    authorization.substring(BEARER_PREFIX.length()).getBytes(StandardCharsets.US_ASCII))) {
                httpResponse.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"toolpick\"");
                httpResponse.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                return;
            }
            chain.doFilter(request, response);
        });
        registration.addUrlPatterns(endpoint);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
