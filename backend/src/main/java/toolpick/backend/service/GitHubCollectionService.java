package toolpick.backend.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import toolpick.backend.repository.GitHubCollectionRepository;

/**
 * GitHub에서 수집한 저장소 정보와 스타 기록의 저장을 담당합니다.
 *
 * 외부 API 호출은 이 서비스에 포함하지 않습니다.
 * 전달받은 데이터를 검증한 뒤 DB에 저장합니다.
 */
@Service
public class GitHubCollectionService {

    private final GitHubCollectionRepository collectionRepository;
    private final TransactionTemplate transactionTemplate;

    public GitHubCollectionService(
        GitHubCollectionRepository collectionRepository,
        TransactionTemplate transactionTemplate
    ) {
        this.collectionRepository = collectionRepository;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * GitHub 검색 결과의 저장소와 스타 기록을 저장합니다.
     *
     * 검색 결과 전체를 하나의 트랜잭션으로 저장합니다.
     *
     * @return 처리한 검색 결과 수
     */
    public int saveSearchResults(
        List<Map<String, Object>> repositories,
        LocalDate snapshotDate
    ) {
        Integer savedCount = transactionTemplate.execute(status -> {
            int count = 0;

            for (Map<String, Object> repository : repositories) {
                saveSearchResult(repository, snapshotDate);
                count++;
            }

            return count;
        });

        if (savedCount == null) {
            throw new IllegalStateException(
                "GitHub 검색 결과 저장 건수를 확인할 수 없습니다."
            );
        }

        return savedCount;
    }

    /**
     * 검색 결과에 없던 기존 저장소의 스타 기록을 저장합니다.
     *
     * 검색 결과 저장과는 별도 트랜잭션입니다.
     *
     * @return 처리한 기존 저장소 수
     */
    public int saveTrackedSnapshots(
        List<TrackedSnapshot> snapshots,
        LocalDate snapshotDate
    ) {
        Integer savedCount = transactionTemplate.execute(status -> {
            int count = 0;

            for (TrackedSnapshot snapshot : snapshots) {
                collectionRepository.upsertStarSnapshot(
                    snapshot.repoId(),
                    snapshotDate,
                    snapshot.stars()
                );

                count++;
            }

            return count;
        });

        if (savedCount == null) {
            throw new IllegalStateException(
                "기존 저장소의 스타 기록 저장 건수를 확인할 수 없습니다."
            );
        }

        return savedCount;
    }

    /**
     * 검색 결과 한 건의 저장소 정보와 스타 기록을 저장합니다.
     */
    private void saveSearchResult(
        Map<String, Object> repository,
        LocalDate snapshotDate
    ) {
        Object githubIdValue = repository.get("id");
        Object starsValue = repository.get("stargazers_count");

        if (!(githubIdValue instanceof Number githubIdNumber)
            || !(starsValue instanceof Number starsNumber)) {

            throw new IllegalStateException(
                "저장소 ID 또는 스타 수가 올바르지 않습니다."
            );
        }

        long githubId = githubIdNumber.longValue();
        int stars = starsNumber.intValue();

        String fullName = (String) repository.get("full_name");
        String htmlUrl = (String) repository.get("html_url");
        String description = (String) repository.get("description");
        String language = (String) repository.get("language");

        if (fullName == null || htmlUrl == null || stars < 0) {
            throw new IllegalStateException(
                "필수 저장소 정보가 누락되었습니다. githubId="
                    + githubId
            );
        }

        long repoId = collectionRepository.upsertRepository(
            githubId,
            fullName,
            htmlUrl,
            description,
            language
        );

        collectionRepository.upsertStarSnapshot(
            repoId,
            snapshotDate,
            stars
        );
    }

    /**
     * 기존 저장소에서 새로 수집한 스타 기록입니다.
     */
    public record TrackedSnapshot(
        long repoId,
        int stars
    ) {
    }
}