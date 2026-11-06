package toolpick.backend.batch;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class DailyPipelineBatchTest {
    @Test
    void 수집이_성공하면_분석을_순서대로_실행한다() {
        GitHubCollectionBatch collection = mock(GitHubCollectionBatch.class);
        RepositoryAnalysisBatch analysis = mock(RepositoryAnalysisBatch.class);
        new DailyPipelineBatch(collection, analysis, false, false).run(null);
        InOrder order = inOrder(collection, analysis);
        order.verify(collection).execute();
        order.verify(analysis).execute();
        order.verifyNoMoreInteractions();
    }

    @Test
    void 수집이_실패하면_분석하지_않고_오류를_전달한다() {
        GitHubCollectionBatch collection = mock(GitHubCollectionBatch.class);
        RepositoryAnalysisBatch analysis = mock(RepositoryAnalysisBatch.class);
        RuntimeException failure = new IllegalStateException("수집 실패");
        doThrow(failure).when(collection).execute();
        DailyPipelineBatch pipeline = new DailyPipelineBatch(collection, analysis, false, false);
        assertSame(failure, assertThrows(RuntimeException.class, () -> pipeline.run(null)));
        verifyNoInteractions(analysis);
    }

    @Test
    void 분석이_실패하면_오류를_전달한다() {
        GitHubCollectionBatch collection = mock(GitHubCollectionBatch.class);
        RepositoryAnalysisBatch analysis = mock(RepositoryAnalysisBatch.class);
        RuntimeException failure = new IllegalStateException("분석 실패");
        doThrow(failure).when(analysis).execute();
        DailyPipelineBatch pipeline = new DailyPipelineBatch(collection, analysis, false, false);
        assertSame(failure, assertThrows(RuntimeException.class, () -> pipeline.run(null)));
    }

    @Test
    void 통합_및_개별_실행_설정이_겹치면_거부한다() {
        GitHubCollectionBatch collection = mock(GitHubCollectionBatch.class);
        RepositoryAnalysisBatch analysis = mock(RepositoryAnalysisBatch.class);
        assertThrows(IllegalStateException.class, () -> new DailyPipelineBatch(collection, analysis, true, false));
        assertThrows(IllegalStateException.class, () -> new DailyPipelineBatch(collection, analysis, false, true));
        verifyNoInteractions(collection, analysis);
    }
}
