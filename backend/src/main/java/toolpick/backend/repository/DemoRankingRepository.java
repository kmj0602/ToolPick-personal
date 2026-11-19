package toolpick.backend.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import toolpick.backend.dto.DemoRankingResponse;

/**
 * 저장소 순위 조회에 필요한 SQL을 실행합니다.
 */
@Repository
public class DemoRankingRepository {
    private static final String SELECT_RANKINGS = RankingEligibility.CANDIDATES_CTE + """
        SELECT * FROM ranking_eligible
        """;
    private static final String TOP_TEN = "ORDER BY star_change DESC, full_name LIMIT 10";


    /**
     * SQL 결과 한 행을 순위 응답 DTO 한 건으로 변환합니다.
     */
    private static final RowMapper<DemoRankingResponse> RANKING_ROW_MAPPER =
        DemoRankingRepository::mapRankingRow;

    private final JdbcTemplate jdbcTemplate;

    public DemoRankingRepository(
        JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;

    }

    /**
     * 전체 저장소 순위를 조회합니다.
     */
    public List<DemoRankingResponse> findRankings() {
        return jdbcTemplate.query(
            SELECT_RANKINGS + TOP_TEN,
            RANKING_ROW_MAPPER
        );
    }

    /**
     * 특정 카테고리의 저장소 순위를 조회합니다.
     *
     * SQL의 ? 자리에 categorySlug를 바인딩합니다.
     */
    public List<DemoRankingResponse> findRankingsByCategory(
        String categorySlug
    ) {
        return jdbcTemplate.query(
            SELECT_RANKINGS + "WHERE category_slug = ?\n" + TOP_TEN,
            RANKING_ROW_MAPPER,
            categorySlug
        );
    }

    /**
     * SQL 결과의 컬럼 이름과 DTO 필드를 연결합니다.
     */
    private static DemoRankingResponse mapRankingRow(
        ResultSet resultSet,
        int rowNumber
    ) throws SQLException {

        return new DemoRankingResponse(
            resultSet.getString("full_name"),
            resultSet.getString("category_slug"),
            resultSet.getString("summary_ko"),
            resultSet.getString("html_url"),
            resultSet.getString("start_date"),
            resultSet.getString("end_date"),
            resultSet.getInt("comparison_days"),
            resultSet.getInt("start_stars"),
            resultSet.getInt("end_stars"),
            resultSet.getInt("star_change")
        );
    }
}