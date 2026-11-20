package toolpick.backend.mcp;

import java.util.regex.Pattern;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;

import toolpick.backend.controller.RankingQuestionController;

@Configuration(proxyBeanMethods = false)
@Profile("mcp")
class ToolPickMcpHttpConfiguration {
    private static final String LOOPBACK_AUTHORITY = "(?:127\\.0\\.0\\.1|localhost)(?::[0-9]{1,5})?";
    private static final Pattern LOOPBACK_HOST = Pattern.compile(LOOPBACK_AUTHORITY, Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOPBACK_ORIGIN =
        Pattern.compile("http://" + LOOPBACK_AUTHORITY, Pattern.CASE_INSENSITIVE);

    @Bean
    FilterRegistrationBean<Filter> mcpOriginFilter(
        @Value("${spring.ai.mcp.server.stateless.mcp-endpoint}") String endpoint
    ) {
        var registration = new FilterRegistrationBean<Filter>((request, response, chain) -> {
            var httpRequest = (HttpServletRequest) request;
            String host = httpRequest.getHeader(HttpHeaders.HOST);
            String origin = httpRequest.getHeader(HttpHeaders.ORIGIN);
            // Local MCP clients can omit Origin. Browser requests must come from loopback.
            if (host == null || !LOOPBACK_HOST.matcher(host).matches()
                || (origin != null && !LOOPBACK_ORIGIN.matcher(origin).matches())) {
                ((HttpServletResponse) response).sendError(HttpServletResponse.SC_FORBIDDEN);
                return;
            }
            chain.doFilter(request, response);
        });
        registration.addUrlPatterns(endpoint, RankingQuestionController.PATH, RankingQuestionController.REPOSITORY_PATH);
        return registration;
    }
}
