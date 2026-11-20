package toolpick.backend.service;

import java.time.LocalDate;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import toolpick.backend.dto.DemoRepositoryDetail;

/** 웹 API와 MCP에서 공유하는 저장소 상세 조회입니다. */
@Service
public class DemoRepositoryDetailService {
    private final JdbcTemplate jdbc;

    public DemoRepositoryDetailService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<DemoRepositoryDetail> findDetail(String name) {
        if (name == null || name.isBlank() || name.length() > 255) {
            throw new IllegalArgumentException("저장소 이름이 올바르지 않습니다.");
        }

        return jdbc.query("""
            WITH latest AS (SELECT max(snapshot_date) AS d FROM star_snapshot),
                 first_seen AS (SELECT repo_id, min(snapshot_date) AS d FROM star_snapshot GROUP BY repo_id)
            SELECT r.full_name, r.html_url, c.category_slug, c.summary_ko,
                   f.d AS first_seen, l.d AS latest_date,
                   s.stars AS current_stars, b.stars AS previous_stars
            FROM repo r CROSS JOIN latest l
            LEFT JOIN first_seen f ON f.repo_id = r.id
            LEFT JOIN demo_repo_classification c ON c.repo_id = r.id
            LEFT JOIN star_snapshot s ON s.repo_id = r.id AND s.snapshot_date = l.d
            LEFT JOIN star_snapshot b ON b.repo_id = r.id AND b.snapshot_date = l.d - 7
            WHERE r.full_name = ?
            LIMIT 1
            """, (rs, i) -> {
                Integer current = rs.getObject("current_stars", Integer.class);
                Integer previous = rs.getObject("previous_stars", Integer.class);
                LocalDate latest = rs.getObject("latest_date", LocalDate.class);
                boolean hasComparison = current != null && previous != null;
                return new DemoRepositoryDetail(rs.getString("full_name"), rs.getString("html_url"),
                    rs.getString("category_slug"), rs.getString("summary_ko"),
                    rs.getObject("first_seen", LocalDate.class), latest,
                    hasComparison ? latest.minusDays(7) : null, current,
                    hasComparison ? current - previous : null);
            }, name).stream().findFirst();
    }
}
