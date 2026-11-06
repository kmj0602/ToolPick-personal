package toolpick.backend.repository;

import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * GitHub 수집 배치의 저장소 정보와 스타 기록을 DB에 저장합니다.
 *
 * 트랜잭션의 시작과 종료는 호출하는 쪽에서 관리합니다.
 */
@Repository
public class GitHubCollectionRepository {

    private final JdbcTemplate jdbcTemplate;

    public GitHubCollectionRepository(
        JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * DB에 저장된 전체 추적 저장소를 ID 순서로 조회합니다.
     */
    public List<RepositoryRow> findAllRepositories() {
        return jdbcTemplate.query(
            """
            SELECT
                id,
                github_id,
                full_name
            FROM repo
            ORDER BY id
            """,
            (resultSet, rowNumber) -> new RepositoryRow(
                resultSet.getLong("id"),
                resultSet.getLong("github_id"),
                resultSet.getString("full_name")
            )
        );
    }

    /**
     * GitHub ID를 기준으로 저장소 정보를 추가하거나 갱신합니다.
     *
     * @return ToolPick DB의 repo.id
     */
    public long upsertRepository(
        long githubId,
        String fullName,
        String htmlUrl,
        String description,
        String language
    ) {
        Long repoId = jdbcTemplate.queryForObject(
            """
            INSERT INTO repo (
                github_id,
                full_name,
                html_url,
                description,
                language
            )
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (github_id)
            DO UPDATE SET
                full_name = EXCLUDED.full_name,
                html_url = EXCLUDED.html_url,
                description = EXCLUDED.description,
                language = EXCLUDED.language,
                updated_at = CURRENT_TIMESTAMP
            RETURNING id
            """,
            Long.class,
            githubId,
            fullName,
            htmlUrl,
            description,
            language
        );

        if (repoId == null) {
            throw new IllegalStateException(
                "저장소의 DB ID를 확인할 수 없습니다. githubId="
                    + githubId
            );
        }

        return repoId;
    }

    /**
     * 저장소의 날짜별 스타 수를 추가하거나 갱신합니다.
     *
     * 같은 저장소를 같은 날짜에 다시 수집하면
     * 해당 날짜의 스타 수와 수집 시각을 갱신합니다.
     */
    public void upsertStarSnapshot(
        long repoId,
        LocalDate snapshotDate,
        int stars
    ) {
        jdbcTemplate.update(
            """
            INSERT INTO star_snapshot (
                repo_id,
                snapshot_date,
                stars
            )
            VALUES (?, ?, ?)
            ON CONFLICT (repo_id, snapshot_date)
            DO UPDATE SET
                stars = EXCLUDED.stars,
                collected_at = CURRENT_TIMESTAMP
            """,
            repoId,
            snapshotDate,
            stars
        );
    }

    /**
     * 수집 대상 비교에 필요한 DB 저장소 정보입니다.
     */
    public record RepositoryRow(
        long repoId,
        long githubId,
        String fullName
    ) {
    }
}