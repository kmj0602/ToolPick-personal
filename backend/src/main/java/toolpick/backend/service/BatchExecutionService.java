package toolpick.backend.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import toolpick.backend.repository.BatchExecutionRepository;

@Service
public class BatchExecutionService {
    private static final Logger log = LoggerFactory.getLogger(BatchExecutionService.class);
    private final BatchExecutionRepository repository;
    private final String summaryPath;
    private final String outputPath;

    public BatchExecutionService(BatchExecutionRepository repository,
            @Value("${GITHUB_STEP_SUMMARY:}") String summaryPath,
            @Value("${GITHUB_OUTPUT:}") String outputPath) {
        this.repository = repository;
        this.summaryPath = summaryPath;
        this.outputPath = outputPath;
    }

    public long startCollection() {
        long id = repository.start("GITHUB_COLLECTION");
        appendSummary("## ToolPick 배치 결과\n\n- GitHub 수집 · Neon 이력 `#%d`".formatted(id));
        return id;
    }

    public long startAnalysis() {
        long id = repository.start("AI_ANALYSIS");
        appendSummary("- AI 분석 · Neon 이력 `#%d`".formatted(id));
        return id;
    }

    public void completeCollection(long id, LocalDate snapshotDate, int searchedCount, int trackedCount) {
        repository.complete(id, searchedCount, trackedCount, null);
        appendSummary("  - 성공 · 수집일 %s · 검색 저장 %d건 · 추가 추적 %d건"
            .formatted(snapshotDate, searchedCount, trackedCount));
        appendActionsLine(outputPath, "collected_date=" + snapshotDate, "출력");
    }

    public void completeAnalysis(long id, int analyzedCount) {
        repository.complete(id, null, null, analyzedCount);
        appendSummary("  - 성공 · 분석 저장 %d건".formatted(analyzedCount));
    }

    // 원래 배치 예외가 이력 저장 실패 때문에 가려지지 않도록 합니다.
    public void recordFailure(long id, RuntimeException original) {
        String errorType = original.getClass().getSimpleName();
        if (errorType.isBlank()) errorType = "RuntimeException";
        if (errorType.length() > 200) errorType = errorType.substring(0, 200);
        Integer analyzedCount;
        try {
            analyzedCount = repository.fail(id, errorType);
        } catch (RuntimeException historyError) {
            log.error("배치 실패 이력 저장 실패: id={}, 오류 종류={}", id,
                historyError.getClass().getSimpleName());
            appendSummary("  - 실패 · `%s` · Neon에 종료 상태를 기록하지 못했습니다.".formatted(errorType));
            return;
        }
        String result = "  - 실패 · `%s`".formatted(errorType);
        if (analyzedCount != null) {
            result += " · 실패 전 분석 저장 %d건".formatted(analyzedCount);
        }
        appendSummary(result);
    }

    private void appendSummary(String line) {
        appendActionsLine(summaryPath, line, "요약");
    }

    private void appendActionsLine(String path, String line, String kind) {
        if (path.isBlank()) return;
        try {
            Files.writeString(Path.of(path), line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | InvalidPathException | SecurityException error) {
            // Actions 파일 오류로 DB에 기록된 배치 상태나 원래 예외를 바꾸지 않습니다.
            log.warn("Actions 배치 {} 쓰기 실패: 오류 종류={}", kind, error.getClass().getSimpleName());
        }
    }
}
