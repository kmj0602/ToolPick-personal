package toolpick.backend.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 수집 기록이 짧아 주간 순위에 포함되지 않은 저장소를 조회합니다. */
@RestController
@RequestMapping("/api/demo")
public class DemoDiscoveryController {
    private final JdbcTemplate jdbcTemplate;

    public DemoDiscoveryController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/discovery")
    public DiscoveryResponse getDiscovery() {
        LocalDate latestDate = jdbcTemplate.queryForObject(
            "SELECT MAX(snapshot_date) FROM star_snapshot", LocalDate.class);
        if (latestDate == null) {
            return new DiscoveryResponse(null, List.of());
        }
        List<DiscoveryItem> items = jdbcTemplate.query("""
            SELECT r.full_name, r.html_url, c.summary_ko,
                   first_seen.first_date, current_snapshot.stars
            FROM star_snapshot AS current_snapshot
            JOIN repo AS r ON r.id = current_snapshot.repo_id
            LEFT JOIN demo_repo_classification AS c ON c.repo_id = r.id
            JOIN (
                SELECT repo_id, MIN(snapshot_date) AS first_date
                FROM star_snapshot GROUP BY repo_id
            ) AS first_seen ON first_seen.repo_id = r.id
            WHERE current_snapshot.snapshot_date = ?
              AND NOT EXISTS (
                  SELECT 1 FROM star_snapshot AS base
                  WHERE base.repo_id = r.id AND base.snapshot_date = ? - 7
              )
            ORDER BY first_seen.first_date DESC, current_snapshot.stars DESC, r.full_name
            LIMIT 10
            """, (rs, rowNum) -> new DiscoveryItem(
                rs.getString("full_name"), rs.getString("html_url"),
                rs.getString("summary_ko"), rs.getObject("first_date", LocalDate.class),
                rs.getInt("stars")), latestDate, latestDate);
        return new DiscoveryResponse(latestDate, items);
    }

    public record DiscoveryResponse(LocalDate latestDate, List<DiscoveryItem> repositories) {}
    public record DiscoveryItem(String fullName, String htmlUrl, String summaryKo,
                                LocalDate firstSeen, int stars) {}
}
