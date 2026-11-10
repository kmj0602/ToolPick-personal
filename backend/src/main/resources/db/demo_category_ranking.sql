-- 최신 스냅샷과 정확히 7일 전 스냅샷의 순변화를 비교합니다.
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
JOIN star_snapshot AS base
    ON base.repo_id = current_snapshot.repo_id
   AND base.snapshot_date = current_snapshot.snapshot_date - 7
WHERE current_snapshot.stars - base.stars > 0
AND c.category_slug = ?
AND c.category_slug <> 'unknown'
AND c.summary_ko IS NOT NULL
ORDER BY star_change DESC, r.full_name
LIMIT 10;