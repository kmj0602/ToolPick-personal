package toolpick.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import toolpick.backend.repository.BatchExecutionRepository;

@Service
public class BatchExecutionService {
    private static final Logger log = LoggerFactory.getLogger(BatchExecutionService.class);
    private final BatchExecutionRepository repository;

    public BatchExecutionService(BatchExecutionRepository repository) {
        this.repository = repository;
    }

    public long startCollection() { return repository.start("GITHUB_COLLECTION"); }
    public long startAnalysis() { return repository.start("AI_ANALYSIS"); }

    public void completeCollection(long id, int searchedCount, int trackedCount) {
        repository.complete(id, searchedCount, trackedCount, null);
    }

    public void completeAnalysis(long id, int analyzedCount) {
        repository.complete(id, null, null, analyzedCount);
    }

    // 원래 배치 예외가 이력 저장 실패 때문에 가려지지 않도록 합니다.
    public void recordFailure(long id, RuntimeException original) {
        String errorType = original.getClass().getSimpleName();
        if (errorType.isBlank()) errorType = "RuntimeException";
        if (errorType.length() > 200) errorType = errorType.substring(0, 200);
        try {
            repository.fail(id, errorType);
        } catch (RuntimeException historyError) {
            log.error("배치 실패 이력 저장 실패: id={}, 오류 종류={}", id,
                historyError.getClass().getSimpleName());
        }
    }
}
