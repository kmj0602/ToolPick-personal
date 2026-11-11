package toolpick.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DriverManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import toolpick.backend.integration.GeminiClient;
import toolpick.backend.integration.GitHubReadmeClient;
import toolpick.backend.repository.BatchExecutionRepository;

/**
 * AI 분석 결과와 배치 완료 건수가 같은 트랜잭션에서
 * 저장되거나 롤백되는지 확인합니다.
 *
 * PostgreSQL 임시 테이블을 사용합니다.
 * 실제 GitHub·Gemini API는 호출하지 않습니다.
 */
class RepositoryAnalysisTransactionTest {

    private Connection connection;

    private SingleConnectionDataSource dataSource;

    private JdbcTemplate jdbcTemplate;

    private GeminiClient geminiClient;

    private GitHubReadmeClient gitHubReadmeClient;

    private RepositoryAnalysisService analysisService;

    @BeforeEach
    void setUp() throws Exception {

        String url = System.getenv("SPRING_DATASOURCE_URL");
        String username = System.getenv("SPRING_DATASOURCE_USERNAME");
        String password = System.getenv("SPRING_DATASOURCE_PASSWORD");

        if (url == null || username == null || password == null) {
            throw new IllegalStateException(
                "DB 환경변수가 없습니다. "
                    + "JUnit 실행 설정의 Environment 탭을 확인하세요."
            );
        }
        
        if (!url.startsWith("jdbc:postgresql://")) {
            throw new IllegalStateException(
                "PostgreSQL JDBC URL을 확인하세요."
            );
        }

        String host = java.net.URI.create(
            url.substring("jdbc:".length())
        ).getHost();

        if (host == null || host.contains("-pooler")) {
            throw new IllegalStateException(
                "이 테스트는 임시 테이블을 사용하므로 "
                    + "Neon 직접 연결 URL이 필요합니다."
            );
        }
        
        // 임시 테이블 검증은 별도로 허용한 경우에만 실행합니다.
        if (!"true".equalsIgnoreCase(
            System.getenv("TOOLPICK_TEMP_DB_TEST")
        )) {
            throw new IllegalStateException(
                "TOOLPICK_TEMP_DB_TEST=true 설정이 필요합니다."
            );
        }

        connection = DriverManager.getConnection(
            url,
            username,
            password
        );

        dataSource = new SingleConnectionDataSource(
            connection,
            true
        );

        jdbcTemplate = new JdbcTemplate(dataSource);

        String databaseName = jdbcTemplate.queryForObject(
            "SELECT current_database()",
            String.class
        );

        if (!"toolpick_DB".equals(databaseName)) {
            throw new IllegalStateException(
                "테스트 대상 DB가 toolpick_DB가 아닙니다. "
                    + "현재 DB: " + databaseName
            );
        }

        /*
         * 임시 스키마를 생성하고 검색 경로를 pg_temp로 제한합니다.
         * 아래 테스트용 테이블이 없을 때 기존 public 테이블을
         * 실수로 사용하지 않도록 하기 위한 설정입니다.
         */
        jdbcTemplate.execute(
            "CREATE TEMP TABLE test_session_marker (id INTEGER)"
        );

        jdbcTemplate.execute(
            "SET search_path TO pg_temp"
        );

        jdbcTemplate.execute(
            """
            CREATE TEMP TABLE repo (
                id BIGINT PRIMARY KEY,
                full_name VARCHAR(255) NOT NULL,
                description TEXT
            )
            """
        );

        jdbcTemplate.execute(
            """
            CREATE TEMP TABLE star_snapshot (
                repo_id BIGINT NOT NULL,
                snapshot_date DATE NOT NULL,
                stars INTEGER NOT NULL
            )
            """
        );

        jdbcTemplate.execute(
            """
            CREATE TEMP TABLE demo_repo_classification (
                repo_id BIGINT PRIMARY KEY,
                category_slug VARCHAR(50) NOT NULL,
                summary_ko TEXT,
                analyzed_at TIMESTAMPTZ
                    DEFAULT CURRENT_TIMESTAMP
            )
            """
        );

        jdbcTemplate.execute(
            """
            CREATE TEMP TABLE batch_execution (
                id BIGINT PRIMARY KEY,
                job_name VARCHAR(32) NOT NULL,
                status VARCHAR(16) NOT NULL,
                analyzed_count INTEGER
            )
            """
        );

        jdbcTemplate.execute("""
            CREATE TEMP TABLE analysis_retry (
                repo_id BIGINT PRIMARY KEY, failure_count INTEGER NOT NULL,
                error_type VARCHAR(40) NOT NULL, status VARCHAR(16) NOT NULL,
                last_failed_at TIMESTAMPTZ NOT NULL, next_retry_at TIMESTAMPTZ,
                updated_at TIMESTAMPTZ NOT NULL
            )
            """);

        // 테스트 전용 저장소와 실행 이력입니다.
        jdbcTemplate.update(
            """
            INSERT INTO repo (id, full_name, description)
            VALUES (?, ?, ?)
            """,
            1L,
            "example/test-tool",
            "테스트용 개발 도구"
        );

        jdbcTemplate.update(
            """
            INSERT INTO batch_execution (
                id,
                job_name,
                status,
                analyzed_count
            )
            VALUES (?, ?, ?, ?)
            """,
            1L,
            "AI_ANALYSIS",
            "RUNNING",
            0
        );

        // 실제 GitHub·Gemini 요청을 보내지 않습니다.
        gitHubReadmeClient = mock(
            GitHubReadmeClient.class
        );

        geminiClient = mock(
            GeminiClient.class
        );

        when(
            gitHubReadmeClient.fetchReadme(
                "example/test-tool"
            )
        ).thenReturn(
            "테스트용 README"
        );

        when(
            geminiClient.generateText(
                org.mockito.ArgumentMatchers.anyString()
            )
        ).thenReturn(
            "dev-tools\n테스트용 개발 도구입니다."
        );

        BatchExecutionRepository executionRepository =
            new BatchExecutionRepository(jdbcTemplate);

        DataSourceTransactionManager transactionManager =
            new DataSourceTransactionManager(dataSource);

        analysisService = new RepositoryAnalysisService(
            jdbcTemplate,
            geminiClient,
            gitHubReadmeClient,
            transactionManager,
            executionRepository
        );
    }

    @AfterEach
    void tearDown() throws Exception {

        // 연결을 닫으면 해당 연결의 임시 테이블도 사라집니다.
        if (connection != null && !connection.isClosed()) {
            connection.close();
        }
    }

    @Test
    void 분석_결과와_완료_건수가_함께_저장된다() {

        int completed =
            analysisService.classifyPendingRepositories(
                1,
                1L
            );

        Integer classificationCount =
            jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM demo_repo_classification
                WHERE repo_id = 1
                """,
                Integer.class
            );

        Integer analyzedCount =
            jdbcTemplate.queryForObject(
                """
                SELECT analyzed_count
                FROM batch_execution
                WHERE id = 1
                """,
                Integer.class
            );

        assertEquals(1, completed);
        assertEquals(1, classificationCount);
        assertEquals(1, analyzedCount);
    }

    @Test
    void 이력_갱신에_실패하면_분석_결과도_롤백된다() {

        /*
         * ID 999 실행 이력은 만들지 않았습니다.
         * 이력 건수 갱신이 실패하면, 그 직전에 저장한
         * 분석 결과도 함께 롤백되어야 합니다.
         */
        assertThrows(
            IllegalStateException.class,
            () -> analysisService.classifyPendingRepositories(
                1,
                999L
            )
        );

        Integer classificationCount =
            jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM demo_repo_classification
                WHERE repo_id = 1
                """,
                Integer.class
            );

        Integer analyzedCount =
            jdbcTemplate.queryForObject(
                """
                SELECT analyzed_count
                FROM batch_execution
                WHERE id = 1
                """,
                Integer.class
            );

        assertEquals(0, classificationCount);
        assertEquals(0, analyzedCount);
    }
    @Test
    void 형식_오류를_기록하고_다른_저장소를_처리한다() {
        jdbcTemplate.update("INSERT INTO repo (id, full_name, description) VALUES (2, 'example/good', 'good')");
        when(gitHubReadmeClient.fetchReadme("example/good")).thenReturn("README");
        when(geminiClient.generateText(org.mockito.ArgumentMatchers.anyString()))
            .thenReturn("잘못된 응답", "dev-tools\n도구입니다.");
        assertThrows(IllegalStateException.class,
            () -> analysisService.classifyPendingRepositories(2, 1L));
        assertEquals("WAITING", jdbcTemplate.queryForObject(
            "SELECT status FROM analysis_retry WHERE repo_id = 1", String.class));
        assertEquals(1, jdbcTemplate.queryForObject(
            "SELECT analyzed_count FROM batch_execution WHERE id = 1", Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM demo_repo_classification WHERE repo_id = 2", Integer.class));
        assertEquals(0, analysisService.classifyPendingRepositories(1, 1L));
    }

    @Test
    void 재시도_성공시_결과와_해결상태를_함께_저장한다() {
        jdbcTemplate.update("""
            INSERT INTO analysis_retry VALUES
                (1, 1, 'INVALID_ANALYSIS', 'WAITING', CURRENT_TIMESTAMP,
                 CURRENT_TIMESTAMP - INTERVAL '1 minute', CURRENT_TIMESTAMP)
            """);
        assertEquals(1, analysisService.classifyPendingRepositories(1, 1L));
        assertEquals("RESOLVED", jdbcTemplate.queryForObject(
            "SELECT status FROM analysis_retry WHERE repo_id = 1", String.class));
    }

}