package toolpick.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import toolpick.backend.repository.GitHubCollectionRepository;

/**
 * GitHub 수집 저장 서비스의 단위 테스트입니다.
 *
 * 실제 GitHub API와 DB 대신 Mockito 객체를 사용합니다.
 */
class GitHubCollectionServiceTest {

    private GitHubCollectionRepository repository;
    private PlatformTransactionManager transactionManager;

    private SimpleTransactionStatus transactionStatus;
    private GitHubCollectionService collectionService;

    @BeforeEach
    void setUp() {
        repository = mock(GitHubCollectionRepository.class);

        transactionManager = mock(
            PlatformTransactionManager.class
        );

        transactionStatus = new SimpleTransactionStatus();

        when(
            transactionManager.getTransaction(
                any(TransactionDefinition.class)
            )
        ).thenReturn(transactionStatus);

        TransactionTemplate transactionTemplate =
            new TransactionTemplate(transactionManager);

        collectionService = new GitHubCollectionService(
            repository,
            transactionTemplate
        );
    }

    @Test
    void saveSearchResults_savesRepositoryAndSnapshot() {
        // 준비: GitHub 검색 결과 한 건과 수집 날짜
        LocalDate snapshotDate = LocalDate.of(2026, 11, 3);

        Map<String, Object> githubRepository = Map.of(
            "id", 12345L,
            "full_name", "example/tool",
            "html_url", "https://github.com/example/tool",
            "description", "개발 도구",
            "language", "Java",
            "stargazers_count", 150
        );

        when(
            repository.upsertRepository(
                12345L,
                "example/tool",
                "https://github.com/example/tool",
                "개발 도구",
                "Java"
            )
        ).thenReturn(10L);

        // 실행
        int savedCount = collectionService.saveSearchResults(
            List.of(githubRepository),
            snapshotDate
        );

        // 검증: 저장소와 해당 날짜의 스타 수가 연결되어 저장되는지
        assertEquals(1, savedCount);

        verify(repository).upsertRepository(
            12345L,
            "example/tool",
            "https://github.com/example/tool",
            "개발 도구",
            "Java"
        );

        verify(repository).upsertStarSnapshot(
            10L,
            snapshotDate,
            150
        );

        verify(transactionManager).commit(transactionStatus);
        verify(transactionManager, never()).rollback(transactionStatus);
    }

    @Test
    void saveSearchResults_rollsBackWhenSnapshotSaveFails() {
        // 준비: 저장소 정보는 처리되지만 스타 기록 저장은 실패
        LocalDate snapshotDate = LocalDate.of(2026, 11, 3);

        Map<String, Object> githubRepository = Map.of(
            "id", 12345L,
            "full_name", "example/tool",
            "html_url", "https://github.com/example/tool",
            "description", "개발 도구",
            "language", "Java",
            "stargazers_count", 150
        );

        when(
            repository.upsertRepository(
                12345L,
                "example/tool",
                "https://github.com/example/tool",
                "개발 도구",
                "Java"
            )
        ).thenReturn(10L);

        doThrow(new IllegalStateException("스타 기록 저장 실패"))
            .when(repository)
            .upsertStarSnapshot(
                10L,
                snapshotDate,
                150
            );

        // 실행 및 검증: 오류가 전달되고 트랜잭션 롤백이 요청되는지
        assertThrows(
            IllegalStateException.class,
            () -> collectionService.saveSearchResults(
                List.of(githubRepository),
                snapshotDate
            )
        );

        verify(transactionManager).rollback(transactionStatus);
        verify(transactionManager, never()).commit(transactionStatus);
    }
}