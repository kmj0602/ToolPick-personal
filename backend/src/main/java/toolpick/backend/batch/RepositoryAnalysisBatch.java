package toolpick.backend.batch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import toolpick.backend.service.BatchExecutionService;
import toolpick.backend.service.RepositoryAnalysisService;

@Component
@ConditionalOnExpression("'${toolpick.analysis.enabled:false}' == 'true' || '${toolpick.pipeline.enabled:false}' == 'true'")
public class RepositoryAnalysisBatch implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(RepositoryAnalysisBatch.class);
    private final RepositoryAnalysisService analysisService;
    private final JdbcTemplate jdbcTemplate;
    private final BatchExecutionService executionService;
    private final int batchSize;

    public RepositoryAnalysisBatch(RepositoryAnalysisService analysisService,
            JdbcTemplate jdbcTemplate, BatchExecutionService executionService,
            @Value("${toolpick.analysis.batch-size:3}") int batchSize) {
        this.analysisService = analysisService;
        this.jdbcTemplate = jdbcTemplate;
        this.executionService = executionService;
        this.batchSize = batchSize;
    }

    @Value("${toolpick.pipeline.enabled:false}")
    private boolean pipelineEnabled;

    @Override
    public void run(ApplicationArguments args) {
        // 통합 실행에서는 DailyPipelineBatch가 순서를 제어합니다.
        if (!pipelineEnabled) {
            execute();
        }
    }

    public void execute() {
        String databaseName = jdbcTemplate.queryForObject("SELECT current_database()", String.class);
        if (!"toolpick_DB".equals(databaseName)) {
            throw new IllegalStateException("분석 대상 DB가 toolpick_DB가 아닙니다. 현재 DB: " + databaseName);
        }
        long executionId = executionService.startAnalysis();
        int completed;
        try {
            log.info("미분류 저장소 분석 시작: database={}, 요청 개수={}", databaseName, batchSize);
            completed = analysisService.classifyPendingRepositories(batchSize, executionId);
        } catch (RuntimeException e) {
            executionService.recordFailure(executionId, e);
            log.error("미분류 저장소 분석 중단: 오류 종류={}", e.getClass().getSimpleName());
            throw e;
        }
        // 분석은 성공했지만 이력 갱신이 실패하면 예외를 전파합니다.
        executionService.completeAnalysis(executionId, completed);
        log.info("미분류 저장소 분석 완료: 저장={}개", completed);
    }
}
