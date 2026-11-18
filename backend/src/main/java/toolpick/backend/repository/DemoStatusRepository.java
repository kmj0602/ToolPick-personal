package toolpick.backend.repository;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import toolpick.backend.dto.DemoStatusResponse;

/**
 * 저장소 수집·분석·순위 현황을 DB에서 조회합니다.
 */
@Repository
public class DemoStatusRepository {

    private static final String STATUS_SQL = """
        WITH latest_date AS (
            SELECT MAX(snapshot_date) AS target_date
            FROM star_snapshot
        ),

        -- 현재 전체 순위 SQL과 같은 조건으로
        -- 순위에 표시할 수 있는 저장소를 찾습니다.
        ranking_eligible AS (
            SELECT current_snapshot.repo_id

            FROM latest_date AS latest

            JOIN star_snapshot AS current_snapshot
                ON current_snapshot.snapshot_date = latest.target_date

            JOIN demo_repo_classification AS classification
                ON classification.repo_id = current_snapshot.repo_id

            JOIN LATERAL (
                SELECT previous_snapshot.stars

                FROM star_snapshot AS previous_snapshot

                WHERE previous_snapshot.repo_id =
                    current_snapshot.repo_id

                  AND previous_snapshot.snapshot_date >=
                    current_snapshot.snapshot_date - 7

                  AND previous_snapshot.snapshot_date <
                    current_snapshot.snapshot_date

                ORDER BY previous_snapshot.snapshot_date ASC
                LIMIT 1
            ) AS base ON TRUE

            WHERE current_snapshot.stars - base.stars > 0
              AND classification.category_slug <> 'unknown'
              AND classification.summary_ko IS NOT NULL
        ),

        stale_batches AS (
            SELECT id, started_at
            FROM batch_execution
            WHERE status = 'RUNNING'
              AND finished_at IS NULL
              AND started_at <= CURRENT_TIMESTAMP - INTERVAL '60 minutes'
        )

        SELECT
            CAST(latest.target_date AS text) AS latest_snapshot_date,

            (
                SELECT COUNT(*)
                FROM repo
            ) AS total_repositories,

            (
                SELECT COUNT(*)
                FROM star_snapshot
                WHERE snapshot_date = latest.target_date
            ) AS latest_snapshot_count,

            (
                SELECT COUNT(*)
                FROM demo_repo_classification
            ) AS analysis_record_count,

            (
                SELECT COUNT(*)

                FROM repo AS repository

                LEFT JOIN demo_repo_classification AS classification
                    ON classification.repo_id = repository.id

                WHERE classification.repo_id IS NULL
                   OR classification.summary_ko IS NULL
            ) AS pending_analysis_count,

            (
                SELECT COUNT(*)
                FROM demo_repo_classification
                WHERE category_slug = 'unknown'
            ) AS unknown_count,

            (
                SELECT COUNT(*)
                FROM ranking_eligible
            ) AS ranking_eligible_count,

            (
                SELECT COUNT(*)
                FROM stale_batches
            ) AS stale_batch_count,

            (
                SELECT id
                FROM stale_batches
                ORDER BY started_at, id
                LIMIT 1
            ) AS oldest_stale_batch_id

        FROM latest_date AS latest
        """;

    private final JdbcTemplate jdbcTemplate;

    public DemoStatusRepository(
        JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 현재 DB의 수집·분석·순위 현황을 조회합니다.
     */
    public DemoStatusResponse findStatus() {

        List<DemoStatusResponse> results = jdbcTemplate.query(
            STATUS_SQL,
            (resultSet, rowNumber) -> new DemoStatusResponse(
                resultSet.getString("latest_snapshot_date"),
                resultSet.getLong("total_repositories"),
                resultSet.getLong("latest_snapshot_count"),
                resultSet.getLong("analysis_record_count"),
                resultSet.getLong("pending_analysis_count"),
                resultSet.getLong("unknown_count"),
                resultSet.getLong("ranking_eligible_count"),
                resultSet.getLong("stale_batch_count"),
                resultSet.getObject("oldest_stale_batch_id", Long.class)
            )
        );

        if (results.isEmpty()) {
            throw new IllegalStateException(
                "수집·분석 현황을 조회하지 못했습니다."
            );
        }

        return results.get(0);
    }
}
