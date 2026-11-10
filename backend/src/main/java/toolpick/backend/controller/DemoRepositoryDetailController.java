package toolpick.backend.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 수집된 저장소의 상세와 관측된 주간 스타 순변화를 조회합니다. */
@RestController
@RequestMapping("/api/demo")
public class DemoRepositoryDetailController {
    private final JdbcTemplate jdbc;

    public DemoRepositoryDetailController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/repository")
    public Detail detail(@RequestParam("name") String name) {
        if (name.isBlank() || name.length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "저장소 이름이 올바르지 않습니다.");
        }
        List<Detail> rows = jdbc.query("""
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
                return new Detail(rs.getString("full_name"), rs.getString("html_url"),
                    rs.getString("category_slug"), rs.getString("summary_ko"),
                    rs.getObject("first_seen", LocalDate.class), latest,
                    current == null || previous == null ? null : latest.minusDays(7),
                    current, current == null || previous == null ? null : current - previous);
            }, name);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND, "저장소를 찾을 수 없습니다.");
        }
        return rows.get(0);
    }
    public record Detail(
        String fullName,
        String htmlUrl,
        String categorySlug,
        String summaryKo,
        LocalDate firstSeen,
        LocalDate latestDate,
        LocalDate startDate,
        Integer currentStars,
        Integer weeklyChange
    ) {}
}
