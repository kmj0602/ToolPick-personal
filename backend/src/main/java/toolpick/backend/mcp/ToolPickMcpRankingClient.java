package toolpick.backend.mcp;

import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import toolpick.backend.mcp.ToolPickMcpTools.WeeklyRankings;
import tools.jackson.databind.json.JsonMapper;

@Component
@Profile("mcp")
public class ToolPickMcpRankingClient {
    private final String endpoint;
    private final JsonMapper mapper;

    public ToolPickMcpRankingClient(
        @Value("${spring.ai.mcp.server.stateless.mcp-endpoint}") String endpoint,
        JsonMapper mapper
    ) {
        this.endpoint = endpoint;
        this.mapper = mapper;
    }

    public WeeklyRankings query(String category, int localPort) {
        var transport = HttpClientStreamableHttpTransport.builder("http://127.0.0.1:" + localPort)
            .endpoint(endpoint)
            .connectTimeout(Duration.ofSeconds(3))
            .build();
        try (var client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build()) {
            client.initialize();
            var result = client.callTool(CallToolRequest.builder(ToolPickMcpTools.WEEKLY_RANKINGS_TOOL)
                .arguments(Map.of("category", category)).build());
            if (Boolean.TRUE.equals(result.isError()) || result.structuredContent() == null) {
                throw new IllegalStateException("MCP 순위 응답을 읽을 수 없습니다.");
            }
            var rankings = mapper.convertValue(result.structuredContent(), WeeklyRankings.class);
            if (!category.equals(rankings.category()) || rankings.items() == null) {
                throw new IllegalStateException("MCP 순위 응답 형식이 올바르지 않습니다.");
            }
            return rankings;
        }
    }
}
