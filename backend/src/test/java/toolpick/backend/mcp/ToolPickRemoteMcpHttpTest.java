package toolpick.backend.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import toolpick.backend.dto.DemoRankingResponse;
import toolpick.backend.dto.DemoRepositoryDetail;
import toolpick.backend.service.DemoRankingService;
import toolpick.backend.service.DemoRepositoryDetailService;
import tools.jackson.databind.json.JsonMapper;

@ActiveProfiles("deploy")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
    "TOOLPICK_REMOTE_MCP_ENABLED=true",
    "TOOLPICK_REMOTE_MCP_TOKEN=fixture-token-only-for-mcp-testing-0001"
})
class ToolPickRemoteMcpHttpTest {
    private static final String AUTH = "Bearer fixture-token-only-for-mcp-testing-0001";
    private static final String REPO = "example/tool";
    private static final String URL = "https://github.com/example/tool";
    private static final String SUMMARY = "보안 검사 도구";
    private static final LocalDate END_DATE = LocalDate.of(2026, 11, 27);
    private static final LocalDate START_DATE = END_DATE.minusDays(7);
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String PUBLISHED_REPO = "published/tool";
    private static final AtomicInteger snapshotRequests = new AtomicInteger();
    private static HttpServer snapshotServer;

    @LocalServerPort
    private int port;
    @MockitoBean
    private JdbcTemplate jdbc;
    @MockitoBean
    private PlatformTransactionManager transactionManager;
    @MockitoBean
    private TransactionTemplate transactionTemplate;
    @MockitoBean
    private DemoRankingService rankings;
    @MockitoBean
    private DemoRepositoryDetailService details;

    @DynamicPropertySource
    static void configurePublishedSnapshot(DynamicPropertyRegistry registry) throws IOException {
        var publishedRow = new DemoRankingResponse(PUBLISHED_REPO, "security", SUMMARY, "https://github.com/" + PUBLISHED_REPO,
            START_DATE.toString(), END_DATE.toString(), 7, 100, 124, 24);
        var publishedDetail = new DemoRepositoryDetail(PUBLISHED_REPO, "https://github.com/" + PUBLISHED_REPO,
            "security", SUMMARY, START_DATE, END_DATE, START_DATE, 124, 24);
        Map<String, List<DemoRankingResponse>> categories = new HashMap<>();
        DemoRankingService.RANKED_CATEGORIES.forEach(category -> categories.put(category, List.of()));
        categories.put("all", List.of(publishedRow));
        categories.put("security", List.of(publishedRow));
        byte[] snapshot = MAPPER.writeValueAsBytes(Map.of(
            "collectedDate", END_DATE.toString(), "rankings", categories, "details", Map.of(PUBLISHED_REPO, publishedDetail),
            "status", Map.of("onlyFixtureField", 42)));
        snapshotServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        snapshotServer.createContext("/data/toolpick-snapshot.json", exchange -> {
            snapshotRequests.incrementAndGet();
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, snapshot.length);
            try (var body = exchange.getResponseBody()) {
                body.write(snapshot);
            }
        });
        snapshotServer.start();
        registry.add("TOOLPICK_PUBLIC_SNAPSHOT_URL", () ->
            "http://127.0.0.1:" + snapshotServer.getAddress().getPort() + "/data/toolpick-snapshot.json");
    }

    @AfterAll
    static void stopSnapshotServer() {
        if (snapshotServer != null) snapshotServer.stop(0);
    }

    @Test
    void authenticatedClientCanListAndCallBothReadOnlyTools() {
        var row = new DemoRankingResponse(REPO, "security", SUMMARY, URL,
            START_DATE.toString(), END_DATE.toString(), 7, 100, 124, 24);
        when(rankings.getRankingsByCategory("security")).thenReturn(List.of(row));
        when(details.findDetail(REPO)).thenReturn(Optional.of(new DemoRepositoryDetail(
            REPO, URL, "security", SUMMARY, START_DATE, END_DATE, START_DATE, 124, 24)));
        var transport = HttpClientStreamableHttpTransport.builder(baseUrl()).endpoint("/mcp")
            .requestBuilder(HttpRequest.newBuilder().header(HttpHeaders.AUTHORIZATION, AUTH)).build();

        try (var client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build()) {
            client.initialize();
            var tools = client.listTools().tools();
            assertThat(tools).extracting(Tool::name).containsExactlyInAnyOrder(
                ToolPickMcpTools.WEEKLY_RANKINGS_TOOL, ToolPickMcpTools.REPOSITORY_DETAIL_TOOL);
            assertThat(tools).allSatisfy(tool -> assertThat(tool.annotations().readOnlyHint()).isTrue());

            var ranking = client.callTool(CallToolRequest.builder(ToolPickMcpTools.WEEKLY_RANKINGS_TOOL)
                .arguments(Map.of("category", "security")).build());
            assertThat(ranking.isError()).isFalse();
            var item = MAPPER.valueToTree(ranking.structuredContent()).path("items").get(0);
            assertThat(item.path("full_name").asString()).isEqualTo(REPO);
            assertThat(item.path("end_date").asString()).isEqualTo(END_DATE.toString());
            assertThat(item.path("star_change").asInt()).isEqualTo(24);

            var detail = client.callTool(CallToolRequest.builder(ToolPickMcpTools.REPOSITORY_DETAIL_TOOL)
                .arguments(Map.of("fullName", item.path("full_name").asString())).build());
            assertThat(detail.isError()).isFalse();
            assertThat(MAPPER.valueToTree(detail.structuredContent()).path("summaryKo").asString()).isEqualTo(SUMMARY);
        }
    }

    @Test
    void rejectsMissingCredentialsWrongCredentialsAndBrowserOrigins() {
        RestClient web = RestClient.create(baseUrl());
        web.post().uri("/mcp").exchange((request, response) -> {
            assertThat(response.getStatusCode().value()).isEqualTo(401);
            assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer ");
            return null;
        });
        int wrongToken = web.post().uri("/mcp").header(HttpHeaders.AUTHORIZATION, "Bearer wrong")
            .exchange((request, response) -> response.getStatusCode().value());
        int browserOrigin = web.post().uri("/mcp").header(HttpHeaders.AUTHORIZATION, AUTH)
            .header(HttpHeaders.ORIGIN, "https://example.org")
            .exchange((request, response) -> response.getStatusCode().value());
        assertThat(wrongToken).isEqualTo(401);
        assertThat(browserOrigin).isEqualTo(403);
        verifyNoInteractions(rankings, details);
    }

    @Test
    void anonymousClientReadsOnlyPublishedRankingAndDetail() {
        var transport = HttpClientStreamableHttpTransport.builder(baseUrl()).endpoint("/public-mcp").build();
        try (var client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build()) {
            assertThat(client.initialize().serverInfo().name()).isEqualTo("toolpick-public");
            assertThat(snapshotRequests.get()).isZero();
            var tools = client.listTools().tools();
            assertThat(tools).extracting(Tool::name).containsExactlyInAnyOrder(
                ToolPickMcpTools.WEEKLY_RANKINGS_TOOL, ToolPickMcpTools.REPOSITORY_DETAIL_TOOL);
            assertThat(tools).allSatisfy(tool -> assertThat(tool.annotations().readOnlyHint()).isTrue());

            var ranking = client.callTool(CallToolRequest.builder(ToolPickMcpTools.WEEKLY_RANKINGS_TOOL)
                .arguments(Map.of("category", "security")).build());
            assertThat(ranking.isError()).isFalse();
            var row = MAPPER.valueToTree(ranking.structuredContent()).path("items").get(0);
            assertThat(row.path("full_name").asString()).isEqualTo(PUBLISHED_REPO);
            assertThat(row.path("end_date").asString()).isEqualTo(END_DATE.toString());
            assertThat(row.path("star_change").asInt()).isEqualTo(24);

            var detail = client.callTool(CallToolRequest.builder(ToolPickMcpTools.REPOSITORY_DETAIL_TOOL)
                .arguments(Map.of("fullName", PUBLISHED_REPO)).build());
            assertThat(detail.isError()).isFalse();
            assertThat(MAPPER.valueToTree(detail.structuredContent()).path("summaryKo").asString()).isEqualTo(SUMMARY);
            var missing = client.callTool(CallToolRequest.builder(ToolPickMcpTools.REPOSITORY_DETAIL_TOOL)
                .arguments(Map.of("fullName", REPO)).build());
            assertThat(missing.isError()).isTrue();
            assertThat(snapshotRequests.get()).isEqualTo(1);
        }
        verifyNoInteractions(rankings, details);
    }

    @Test
    void publicMcpRejectsUnrecognizedBrowserOrigins() {
        int status = RestClient.create(baseUrl()).post().uri("/public-mcp")
            .header(HttpHeaders.ORIGIN, "https://example.org")
            .exchange((request, response) -> response.getStatusCode().value());
        assertThat(status).isEqualTo(403);
    }

    @Test
    void missingOrInvalidServerTokenLeavesMcpInaccessible() throws Exception {
        FilterChain chain = mock(FilterChain.class);
        for (String token : List.of("", "short-token")) {
            var filter = new ToolPickRemoteMcpHttpConfiguration().remoteMcpAccessFilter("/mcp", token);
            var response = new MockHttpServletResponse();
            filter.getFilter().doFilter(new MockHttpServletRequest("POST", "/mcp"), response, chain);
            assertThat(response.getStatus()).isEqualTo(503);
        }
        verifyNoInteractions(chain);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + port;
    }
}
