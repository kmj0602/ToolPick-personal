package toolpick.backend.batch;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;

import toolpick.backend.service.BatchExecutionService;
import toolpick.backend.service.RepositoryAnalysisService;

class RepositoryAnalysisBatchTest {

    private JdbcTemplate jdbcTemplate;
    private RepositoryAnalysisService analysisService;
    private BatchExecutionService executionService;
    private ApplicationArguments arguments;

    private RepositoryAnalysisBatch batch;

    @BeforeEach
    void setUp() {

        // 실제 DB와 외부 API를 호출하지 않는 가짜 객체입니다.
        jdbcTemplate = mock(JdbcTemplate.class);

        analysisService = mock(
            RepositoryAnalysisService.class
        );

        executionService = mock(
            BatchExecutionService.class
        );

        arguments = mock(ApplicationArguments.class);

        // 테스트에서는 최대 3개 분석을 요청하도록 설정합니다.
        batch = new RepositoryAnalysisBatch(
            analysisService,
            jdbcTemplate,
            executionService,
            3
        );
    }

    @Test
    void 분석이_성공하면_완료_건수를_이력에_전달한다() {

        // DB 이름 확인 결과를 가정합니다.
        when(
            jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
            )
        ).thenReturn("toolpick_DB");

        // 실행 이력 ID가 1이라고 가정합니다.
        when(
            executionService.startAnalysis()
        ).thenReturn(1L);

        // 3개를 요청했고, 실제로는 2개를 분석했다고 가정합니다.
        when(
            analysisService.classifyPendingRepositories(3, 1L)
        ).thenReturn(2);

        assertDoesNotThrow(() -> batch.run(arguments));

        // 분석 서비스에 실행 이력 ID가 전달됐는지 확인합니다.
        verify(analysisService)
            .classifyPendingRepositories(3, 1L);

        // 실제 완료 건수 2개가 이력 서비스에 전달됐는지 확인합니다.
        verify(executionService)
            .completeAnalysis(1L, 2);
    }

    @Test
    void 분석_중_오류가_발생하면_실패_이력을_기록한다() {

        when(
            jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
            )
        ).thenReturn("toolpick_DB");

        when(
            executionService.startAnalysis()
        ).thenReturn(1L);

        RuntimeException failure = new IllegalStateException(
            "분석 중 오류 발생"
        );

        when(
            analysisService.classifyPendingRepositories(3, 1L)
        ).thenThrow(failure);

        RuntimeException thrown = assertThrows(
            RuntimeException.class,
            () -> batch.run(arguments)
        );

        // 원래 오류가 그대로 전달됐는지 확인합니다.
        assertSame(failure, thrown);

        // 실패 이력을 남기는 메서드가 호출됐는지 확인합니다.
        verify(executionService)
            .recordFailure(1L, failure);
    }

    @Test
    void 대상_DB가_다르면_분석을_시작하지_않는다() {

        when(
            jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
            )
        ).thenReturn("toolpick_dev");

        assertThrows(
            IllegalStateException.class,
            () -> batch.run(arguments)
        );

        // 다른 DB에서는 분석이나 배치 이력 저장을 시작하지 않습니다.
        verifyNoInteractions(analysisService, executionService);
    }
}