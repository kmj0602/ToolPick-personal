package toolpick.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import toolpick.backend.dto.DemoRankingResponse;
import toolpick.backend.service.DemoRankingService;

/**
 * 개인 개발 환경의 순위 조회 API입니다.
 */
@RestController
@RequestMapping("/api/demo")
public class DemoRankingController {

    private final DemoRankingService rankingService;

    public DemoRankingController(
        DemoRankingService rankingService
    ) {
        this.rankingService = rankingService;
    }

    /**
     * 전체 저장소 순위.
     *
     * GET /api/demo/rankings
     */
    @GetMapping("/rankings")
    public List<DemoRankingResponse> getRankings() {
        return rankingService.getRankings();
    }

    /**
     * 선택한 카테고리의 저장소 순위.
     *
     * GET /api/demo/rankings/{categorySlug}
     */
    @GetMapping("/rankings/{categorySlug}")
    public List<DemoRankingResponse> getRankingsByCategory(
        @PathVariable("categorySlug") String categorySlug
    ) {

        try {
            return rankingService.getRankingsByCategory(
                categorySlug
            );

        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                e.getMessage(),
                e
            );
        }
    }
}