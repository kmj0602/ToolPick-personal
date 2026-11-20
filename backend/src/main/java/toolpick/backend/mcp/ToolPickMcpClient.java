package toolpick.backend.mcp;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import toolpick.backend.dto.DemoRepositoryDetail;
import toolpick.backend.mcp.ToolPickMcpTools.WeeklyRankings;
import tools.jackson.databind.json.JsonMapper;

@Component
@Profile("mcp")
public class ToolPickMcpClient {
    private final String endpoint;
    private final JsonMapper mapper;

    public ToolPickMcpClient(
        @Value("${spring.ai.mcp.server.stateless.mcp-endpoint}") String endpoint,
        JsonMapper mapper
    ) {
        this.endpoint = endpoint;
        this.mapper = mapper;
    }

    public WeeklyRankings queryRankings(String category, int localPort) {
        var result = callTool(ToolPickMcpTools.WEEKLY_RANKINGS_TOOL, Map.of("category", category), localPort);
        var rankings = decode(result, WeeklyRankings.class);
        if (!category.equals(rankings.category()) || rankings.items() == null) {
            throw new IllegalStateException("MCP 순위 응답 형식이 올바르지 않습니다.");
        }
        return rankings;
    }

    public Optional<DemoRepositoryDetail> findRepository(String fullName, int localPort) {
        var result = callTool(ToolPickMcpTools.REPOSITORY_DETAIL_TOOL, Map.of("fullName", fullName), localPort);
        if (Boolean.TRUE.equals(result.isError()) && result.content().stream().anyMatch(
            // Spring AI prefixes the tool's exception message before returning it as text.
            content -> content instanceof TextContent text && text.text().endsWith(ToolPickMcpTools.REPOSITORY_NOT_FOUND)
        )) {
            return Optional.empty();
        }
        var detail = decode(result, DemoRepositoryDetail.class);
        if (!fullName.equals(detail.fullName())) {
            throw new IllegalStateException("MCP 저장소 이름이 요청과 다릅니다.");
        }
        return Optional.of(detail);
    }

    private <T> T decode(CallToolResult result, Class<T> type) {
        if (Boolean.TRUE.equals(result.isError()) || result.structuredContent() == null) {
            throw new IllegalStateException("MCP 응답을 읽을 수 없습니다.");
        }
        return mapper.convertValue(result.structuredContent(), type);
    }

    private CallToolResult callTool(String name, Map<String, Object> arguments, int localPort) {
        var transport = HttpClientStreamableHttpTransport.builder("http://127.0.0.1:" + localPort)
            .endpoint(endpoint)
            .connectTimeout(Duration.ofSeconds(3))
            .build();
        try (var client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build()) {
            client.initialize();
            return client.callTool(CallToolRequest.builder(name).arguments(arguments).build());
        }
    }
}
