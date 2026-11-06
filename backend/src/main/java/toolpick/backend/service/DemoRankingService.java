package toolpick.backend.service;

import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import toolpick.backend.dto.DemoRankingResponse;
import toolpick.backend.repository.DemoRankingRepository;

/**
 * 저장소 순위 조회와 카테고리 유효성 검사를 담당합니다.
 */
@Service
public class DemoRankingService {

    private static final Set<String> ALLOWED_CATEGORIES = Set.of(
        "ai-agent",
        "dev-tools",
        "frontend",
        "backend",
        "data",
        "devops",
        "security",
        "productivity",
        "unknown"
    );

    private final DemoRankingRepository rankingRepository;

    public DemoRankingService(
        DemoRankingRepository rankingRepository
    ) {
        this.rankingRepository = rankingRepository;
    }

    /**
     * 전체 저장소 순위를 반환합니다.
     */
    public List<DemoRankingResponse> getRankings() {
        return rankingRepository.findRankings();
    }

    /**
     * 허용된 카테고리의 저장소 순위를 반환합니다.
     *
     * unknown은 기존 API 동작을 유지하기 위해 허용하지만,
     * 현재 SQL이 unknown을 제외하므로 결과는 빈 목록입니다.
     */
    public List<DemoRankingResponse> getRankingsByCategory(
        String categorySlug
    ) {

        if (categorySlug == null
            || !ALLOWED_CATEGORIES.contains(categorySlug)) {

            throw new IllegalArgumentException(
                "지원하지 않는 카테고리입니다: " + categorySlug
            );
        }

        return rankingRepository.findRankingsByCategory(
            categorySlug
        );
    }
}