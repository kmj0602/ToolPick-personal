package toolpick.backend.mcp;

import java.net.URI;
import java.util.List;
import java.util.Set;

import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;

import org.springframework.ai.mcp.annotation.provider.tool.SyncStatelessMcpToolProvider;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

@Configuration(proxyBeanMethods = false)
@Profile("deploy")
class PublicMcpConfiguration {
    private static final Set<String> WEB_ORIGINS = Set.of("https://chatgpt.com", "https://claude.ai");

    @Bean
    RouterFunction<ServerResponse> publicMcpRoutes(
        @Value("${TOOLPICK_PUBLIC_SNAPSHOT_URL:https://toolpick-public.onrender.com/data/toolpick-snapshot.json}")
        URI snapshotUri
    ) {
        var snapshot = new PublishedMcpSnapshot(snapshotUri);
        var tools = new ToolPickMcpTools(() -> snapshot.rankings("all"), snapshot::rankings, snapshot::detail);
        var transport = WebMvcStatelessServerTransport.builder().messageEndpoint("/public-mcp").build();
        McpServer.sync(transport)
            .serverInfo("toolpick-public", "1.0.0")
            .instructions("Use ToolPick's published snapshot. Call weekly rankings first, then look up a selected full_name. "
                + "Include comparison dates, star change, and GitHub links in answers.")
            .capabilities(ServerCapabilities.builder().tools(false).build())
            .tools(new SyncStatelessMcpToolProvider(List.of(tools)).getToolSpecifications())
            .immediateExecution(true)
            .build();

        // 이 서버와 전송 객체는 별도 빈으로 등록하지 않아 기존 토큰 MCP 자동 설정과 충돌하지 않습니다.
        return transport.getRouterFunction().filter((request, next) -> {
            String origin = request.headers().firstHeader(HttpHeaders.ORIGIN);
            if (origin != null && !WEB_ORIGINS.contains(origin)) {
                return ServerResponse.status(HttpStatus.FORBIDDEN).build();
            }
            return next.handle(request);
        });
    }
}
