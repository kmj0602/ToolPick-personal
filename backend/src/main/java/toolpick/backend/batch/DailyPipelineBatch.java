package toolpick.backend.batch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** GitHub 수집 성공 후 AI 분석을 실행합니다. */
@Component
@ConditionalOnProperty(name = "toolpick.pipeline.enabled", havingValue = "true")
public class DailyPipelineBatch implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DailyPipelineBatch.class);
    private final GitHubCollectionBatch collectionBatch;
    private final RepositoryAnalysisBatch analysisBatch;

    public DailyPipelineBatch(
            GitHubCollectionBatch collectionBatch,
            RepositoryAnalysisBatch analysisBatch,
            @Value("${toolpick.collection.enabled:false}") boolean collectionEnabled,
            @Value("${toolpick.analysis.enabled:false}") boolean analysisEnabled) {
        if (collectionEnabled || analysisEnabled) {
            throw new IllegalStateException(
                "통합 배치 사용 시 toolpick.collection.enabled와 "
                + "toolpick.analysis.enabled를 모두 false로 설정하세요."
            );
        }
        this.collectionBatch = collectionBatch;
        this.analysisBatch = analysisBatch;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("통합 배치 시작: GitHub 수집 후 AI 분석");
        try {
            collectionBatch.execute();
            log.info("GitHub 수집 완료: AI 분석을 시작합니다.");
            analysisBatch.execute();
            log.info("통합 배치 완료");
        } catch (RuntimeException e) {
            log.error("통합 배치 중단: 오류 종류={}", e.getClass().getSimpleName());
            throw e;
        }
    }
}
