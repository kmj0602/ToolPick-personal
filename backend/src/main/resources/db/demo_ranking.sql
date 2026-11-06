-- 가장 최근 수집일을 기준으로 최대 7일간의 스타 변화를 조회합니다.
-- 비교 기간이 7일보다 짧으면 실제 비교 일수를 함께 표시합니다.

WITH latest_date AS (
    SELECT MAX(snapshot_date) AS target_date
    FROM star_snapshot
)
SELECT
    r.full_name,
    c.category_slug,
    c.summary_ko,
    r.html_url,
    CAST(base.snapshot_date AS text) AS start_date,
    CAST(current_snapshot.snapshot_date AS text) AS end_date,
    current_snapshot.snapshot_date - base.snapshot_date AS comparison_days,
    base.stars AS start_stars,
    current_snapshot.stars AS end_stars,
    current_snapshot.stars - base.stars AS star_change
FROM latest_date AS latest
JOIN star_snapshot AS current_snapshot
    ON current_snapshot.snapshot_date = latest.target_date
JOIN repo AS r
    ON r.id = current_snapshot.repo_id
JOIN demo_repo_classification AS c
    ON c.repo_id = r.id
JOIN LATERAL (
    SELECT
        previous_snapshot.snapshot_date,
        previous_snapshot.stars
    FROM star_snapshot AS previous_snapshot
    WHERE previous_snapshot.repo_id = current_snapshot.repo_id
      AND previous_snapshot.snapshot_date >= current_snapshot.snapshot_date - 7
      AND previous_snapshot.snapshot_date < current_snapshot.snapshot_date
    ORDER BY previous_snapshot.snapshot_date ASC
    LIMIT 1
) AS base ON TRUE
WHERE current_snapshot.stars - base.stars > 0
  AND c.category_slug <> 'unknown'
  AND c.summary_ko IS NOT NULL
ORDER BY star_change DESC, r.full_name
LIMIT 10;