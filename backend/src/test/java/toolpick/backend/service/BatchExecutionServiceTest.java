package toolpick.backend.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import toolpick.backend.repository.BatchExecutionRepository;

class BatchExecutionServiceTest {
    @TempDir
    Path tempDir;

    private final BatchExecutionRepository repository = mock(BatchExecutionRepository.class);

    @Test
    void reportsBothHistoryIdsAndSuccessfulCounts() throws Exception {
        Path summary = tempDir.resolve("summary.md");
        Path output = tempDir.resolve("output");
        var service = new BatchExecutionService(repository, summary.toString(), output.toString());
        when(repository.start("GITHUB_COLLECTION")).thenReturn(30L);
        when(repository.start("AI_ANALYSIS")).thenReturn(31L);

        service.completeCollection(service.startCollection(), LocalDate.of(2026, 11, 27), 20, 458);
        service.completeAnalysis(service.startAnalysis(), 10);

        assertEquals("""
            ## ToolPick 배치 결과

            - GitHub 수집 · Neon 이력 `#30`
              - 성공 · 수집일 2026-11-27 · 검색 저장 20건 · 추가 추적 458건
            - AI 분석 · Neon 이력 `#31`
              - 성공 · 분석 저장 10건
            """, Files.readString(summary));
        assertEquals("collected_date=2026-11-27\n", Files.readString(output));
        verify(repository).complete(30L, 20, 458, null);
        verify(repository).complete(31L, null, null, 10);
    }

    @Test
    void reportsSavedCountOnPartialFailureWithoutExposingTheMessage() throws Exception {
        Path summary = tempDir.resolve("summary.md");
        var service = new BatchExecutionService(repository, summary.toString(), "");
        when(repository.start("AI_ANALYSIS")).thenReturn(23L);
        when(repository.fail(23L, "IllegalStateException")).thenReturn(5);

        service.recordFailure(service.startAnalysis(), new IllegalStateException("private error detail"));

        String result = Files.readString(summary);
        assertTrue(result.contains("AI 분석 · Neon 이력 `#23`"));
        assertTrue(result.contains("실패 · `IllegalStateException` · 실패 전 분석 저장 5건"));
        assertFalse(result.contains("private error detail"));
    }

    @Test
    void doesNotReportAnAnalysisCountForCollectionFailure() throws Exception {
        Path summary = tempDir.resolve("summary.md");
        Path output = tempDir.resolve("output");
        var service = new BatchExecutionService(repository, summary.toString(), output.toString());
        when(repository.start("GITHUB_COLLECTION")).thenReturn(30L);
        when(repository.fail(30L, "IllegalStateException")).thenReturn(null);

        service.recordFailure(service.startCollection(), new IllegalStateException());

        assertTrue(Files.readString(summary).contains("실패 · `IllegalStateException`\n"));
        assertFalse(Files.readString(summary).contains("분석 저장"));
        assertFalse(Files.exists(output));
        verify(repository).fail(30L, "IllegalStateException");
    }

    @Test
    void summaryWriteFailureDoesNotChangeTheDatabaseOutcome() {
        var service = new BatchExecutionService(repository, tempDir.toString(), "");

        assertDoesNotThrow(() -> service.completeAnalysis(31L, 10));

        verify(repository).complete(31L, null, null, 10);
    }
}
