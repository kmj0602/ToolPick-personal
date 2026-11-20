package toolpick.backend.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import toolpick.backend.dto.DemoRankingResponse;
import toolpick.backend.dto.DemoRepositoryDetail;
import toolpick.backend.integration.GeminiClient;
import toolpick.backend.repository.DemoRankingRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ActiveProfiles("mcp")
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration"
)
class ToolPickMcpHttpTest {
    private static final String RANKINGS = "toolpick_weekly_rankings";
    private static final String DETAIL = "toolpick_repository_detail";
    private static final String REPO = "example/tool";
    private static final String URL = "https://github.com/example/tool";
    private static final LocalDate LATEST = LocalDate.of(2026, 11, 19);
    private static final String SUMMARY = "저장소 변경 사항을 분석하는 도구";

    @LocalServerPort
    private int port;

    @MockitoBean
    private DemoRankingRepository rankingRepository;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private GeminiClient gemini;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private McpSyncClient mcp;
    private RestClient web;

    @BeforeEach
    void connect() {
        String baseUrl = "http://127.0.0.1:" + port;
        mcp = McpClient.sync(HttpClientStreamableHttpTransport.builder(baseUrl).endpoint("/mcp").build())
            .requestTimeout(Duration.ofSeconds(10))
            .build();
        mcp.initialize();
        web = RestClient.create(baseUrl);
    }

    @AfterEach
    void close() {
        if (mcp != null) {
            mcp.close();
        }
    }

    @Test
    void exposesOnlyTheTwoReadOnlyTools() {
        List<Tool> tools = mcp.listTools().tools();
        assertThat(tools).extracting(Tool::name).containsExactlyInAnyOrder(RANKINGS, DETAIL);
        assertThat(tools).allSatisfy(tool -> assertThat(tool.annotations().readOnlyHint()).isTrue());
    }

    @Test
    void rejectsRequestsFromNonLocalBrowserOrigins() {
        HttpStatus status = web.post().uri("/mcp").header(HttpHeaders.ORIGIN, "https://example.org")
            .exchange((request, response) -> HttpStatus.valueOf(response.getStatusCode().value()));
        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void returnsTheSameRankingAsTheWebApi() {
        var row = new DemoRankingResponse(REPO, "security", SUMMARY, URL,
            LATEST.minusDays(7).toString(), LATEST.toString(), 7, 100, 124, 24);
        when(rankingRepository.findRankings()).thenReturn(List.of(row));
        when(rankingRepository.findRankingsByCategory("security")).thenReturn(List.of(row));

        JsonNode categoryRanking = successful(RANKINGS, Map.of("category", "security"));
        assertThat(categoryRanking.path("category").asString()).isEqualTo("security");
        assertThat(categoryRanking.path("items")).isEqualTo(
            web.get().uri("/api/demo/rankings/security").retrieve().body(JsonNode.class));
        assertThat(categoryRanking.path("items").get(0).path("star_change").asInt()).isEqualTo(24);

        JsonNode overallRanking = successful(RANKINGS, Map.of());
        assertThat(overallRanking.path("category").asString()).isEqualTo("all");
        assertThat(overallRanking.path("items")).isEqualTo(
            web.get().uri("/api/demo/rankings").retrieve().body(JsonNode.class));
    }

    @Test
    void returnsTheSameRepositoryDetailAsTheWebApi() throws Exception {
        stubDetail(100);
        JsonNode detail = successful(DETAIL, Map.of("fullName", REPO));
        assertThat(detail).isEqualTo(
            web.get().uri("/api/demo/repository?name={name}", REPO).retrieve().body(JsonNode.class));
        assertThat(detail.path("weeklyChange").asInt()).isEqualTo(24);
        assertThat(detail.path("startDate").asString()).isEqualTo(LATEST.minusDays(7).toString());
    }

    @Test
    void retainsTheLatestObservationWhenThePreviousSnapshotIsMissing() throws Exception {
        stubDetail(null);
        JsonNode detail = successful(DETAIL, Map.of("fullName", REPO));
        assertThat(detail.path("currentStars").asInt()).isEqualTo(124);
        assertThat(detail.path("startDate").isNull()).isTrue();
        assertThat(detail.path("weeklyChange").isNull()).isTrue();
    }

    @Test
    void distinguishesAnEmptyRankingFromInputErrorsAndMissingRepositories() {
        when(rankingRepository.findRankingsByCategory("devops")).thenReturn(List.of());
        assertThat(successful(RANKINGS, Map.of("category", "devops")).path("items").size()).isZero();

        assertToolError(RANKINGS, Map.of("category", "invalid"), "지원하지 않는 카테고리");
        assertToolError(DETAIL, Map.of("fullName", "invalid"), "owner/repository");
        assertToolError(DETAIL, Map.of("fullName", "example/missing"), "저장소를 찾을 수 없습니다");
    }

    @Test
    void rankingQuestionUsesMcpAndReturnsTheSameRowsAsTheWebRanking() {
        String question = "이번 주 보안 도구 중 스타가 많이 늘어난 저장소는?";
        var row = new DemoRankingResponse(REPO, "security", SUMMARY, URL,
            LATEST.minusDays(7).toString(), LATEST.toString(), 7, 100, 124, 24);
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.generateText(contains(question))).thenReturn("security\n");
        when(rankingRepository.findRankingsByCategory("security")).thenReturn(List.of(row));

        JsonNode response = web.post().uri("/api/demo/ranking-questions").body(Map.of("question", question))
            .retrieve().body(JsonNode.class);
        assertThat(response.path("category").asString()).isEqualTo("security");
        assertThat(response.path("items")).isEqualTo(
            web.get().uri("/api/demo/rankings/security").retrieve().body(JsonNode.class));
    }

    @Test
    void rankingQuestionReturnsAnEmptyListForAValidOverallRanking() {
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.generateText(anyString())).thenReturn("all");
        when(rankingRepository.findRankings()).thenReturn(List.of());

        JsonNode response = web.post().uri("/api/demo/ranking-questions").body(Map.of("question", "이번 주 전체 순위는?"))
            .retrieve().body(JsonNode.class);
        assertThat(response.path("category").asString()).isEqualTo("all");
        assertThat(response.path("items").isArray()).isTrue();
        assertThat(response.path("items").size()).isZero();
    }

    @Test
    void rankingQuestionRejectsUnsupportedAndInvalidModelDecisions() {
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.generateText(anyString())).thenReturn("unsupported", "category: security");

        assertThat(questionStatus("이 저장소의 라이선스는?")).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(questionStatus("이번 주 보안 도구 순위는?")).isEqualTo(HttpStatus.BAD_GATEWAY);
        verifyNoInteractions(rankingRepository);
    }

    @Test
    void rankingQuestionValidatesInputAndReportsMissingConfiguration() {
        JsonNode status = web.get().uri("/api/demo/ranking-questions").retrieve().body(JsonNode.class);
        assertThat(status.path("enabled").asBoolean()).isFalse();
        assertThat(questionStatus("   ")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(questionStatus("가".repeat(201))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(questionStatus("이번 주 전체 순위는?")).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        verifyNoInteractions(rankingRepository);
    }

    @Test
    void rankingQuestionReportsDependencyFailures() {
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.generateText(anyString()))
            .thenThrow(new ResourceAccessException("test Gemini timeout")).thenReturn("security");
        when(rankingRepository.findRankingsByCategory("security"))
            .thenThrow(new DataAccessResourceFailureException("test data source"));

        assertThat(questionStatus("이번 주 보안 도구 순위는?")).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(questionStatus("이번 주 보안 도구 순위는?")).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void rankingAnswerShowsTheSameRepositoryThroughMcpWithoutASecondGeminiCall() throws Exception {
        stubDetail(100);

        JsonNode detail = web.get().uri("/api/demo/ranking-questions/repository?name={name}", REPO)
            .retrieve().body(JsonNode.class);
        assertThat(detail).isEqualTo(
            web.get().uri("/api/demo/repository?name={name}", REPO).retrieve().body(JsonNode.class));
        assertThat(detail.path("summaryKo").asString()).isEqualTo(SUMMARY);
        verifyNoInteractions(gemini);
    }

    @Test
    void rankingAnswerSupportsMissingComparisonSnapshot() throws Exception {
        stubDetail(null);
        JsonNode detail = web.get().uri("/api/demo/ranking-questions/repository?name={name}", REPO)
            .retrieve().body(JsonNode.class);
        assertThat(detail.path("currentStars").asInt()).isEqualTo(124);
        assertThat(detail.path("weeklyChange").isNull()).isTrue();
        assertThat(detail.path("startDate").isNull()).isTrue();
    }

    @Test
    void rankingAnswerDistinguishesInvalidMissingAndFailedRepositoryLookups() {
        when(jdbc.query(contains("WHERE r.full_name = ?"),
            ArgumentMatchers.<RowMapper<DemoRepositoryDetail>>any(), eq("example/unavailable")))
            .thenThrow(new DataAccessResourceFailureException("test data source"));
        assertThat(repositoryStatus("invalid")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(repositoryStatus("example/missing")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(repositoryStatus("example/unavailable")).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    private HttpStatus repositoryStatus(String name) {
        return web.get().uri("/api/demo/ranking-questions/repository?name={name}", name)
            .exchange((request, response) -> HttpStatus.valueOf(response.getStatusCode().value()));
    }

    private HttpStatus questionStatus(String question) {
        return web.post().uri("/api/demo/ranking-questions").body(Map.of("question", question))
            .exchange((request, response) -> HttpStatus.valueOf(response.getStatusCode().value()));
    }

    private JsonNode successful(String tool, Map<String, Object> args) {
        CallToolResult result = mcp.callTool(CallToolRequest.builder(tool).arguments(args).build());
        assertThat(result.isError()).describedAs("%s", result.content()).isFalse();
        return mapper.valueToTree(result.structuredContent());
    }

    private void assertToolError(String tool, Map<String, Object> args, String message) {
        CallToolResult result = mcp.callTool(CallToolRequest.builder(tool).arguments(args).build());
        assertThat(result.isError()).isTrue();
        assertThat(result.content().toString()).contains(message);
    }

    private void stubDetail(Integer previousStars) throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getString("full_name")).thenReturn(REPO);
        when(row.getString("html_url")).thenReturn(URL);
        when(row.getString("category_slug")).thenReturn("security");
        when(row.getString("summary_ko")).thenReturn(SUMMARY);
        when(row.getObject("latest_date", LocalDate.class)).thenReturn(LATEST);
        when(row.getObject("first_seen", LocalDate.class)).thenReturn(LATEST.minusDays(7));
        when(row.getObject("current_stars", Integer.class)).thenReturn(124);
        when(row.getObject("previous_stars", Integer.class)).thenReturn(previousStars);
        when(jdbc.query(contains("WHERE r.full_name = ?"),
            ArgumentMatchers.<RowMapper<DemoRepositoryDetail>>any(), eq(REPO)))
            .thenAnswer(invocation -> {
                RowMapper<?> rowMapper = invocation.getArgument(1);
                return List.of(rowMapper.mapRow(row, 0));
            });
    }
}
