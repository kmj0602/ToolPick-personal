package toolpick.backend.controller;

import java.util.Map;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import toolpick.backend.dto.DemoRepositoryDetail;
import toolpick.backend.integration.GeminiClient;
import toolpick.backend.mcp.ToolPickMcpClient;
import toolpick.backend.mcp.ToolPickMcpTools;
import toolpick.backend.mcp.ToolPickMcpTools.WeeklyRankings;

/** 주간 순위 질문을 분류하고 로컬 MCP의 조회 결과를 반환합니다. */
@RestController
@Profile("mcp")
public class RankingQuestionController {
    public static final String PATH = "/api/demo/ranking-questions";
    public static final String REPOSITORY_PATH = PATH + "/repository";
    private static final Logger log = LoggerFactory.getLogger(RankingQuestionController.class);

    private final GeminiClient gemini;
    private final ToolPickMcpClient mcp;

    public RankingQuestionController(GeminiClient gemini, ToolPickMcpClient mcp) {
        this.gemini = gemini;
        this.mcp = mcp;
    }

    @GetMapping(PATH)
    public Map<String, Boolean> availability() {
        return Map.of("enabled", gemini.isConfigured());
    }

    @PostMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    public WeeklyRankings ask(@RequestBody Question body, HttpServletRequest request) {
        String question = RankingQuestionCategory.validate(body.question());
        if (!gemini.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "AI 질문 기능 설정을 확인해 주세요.");
        }

        String category = RankingQuestionCategory.classify(question, gemini::generateText);
        try {
            return mcp.queryRankings(category, request.getLocalPort());
        } catch (RuntimeException e) {
            log.warn("웹 질문의 MCP 순위 조회 실패: {}", e.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "MCP 순위를 가져오지 못했습니다.");
        }
    }

    @GetMapping(REPOSITORY_PATH)
    public DemoRepositoryDetail repository(@RequestParam String name, HttpServletRequest request) {
        if (!ToolPickMcpTools.isRepositoryFullName(name)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "저장소 이름은 owner/repository 형식으로 입력하세요.");
        }
        Optional<DemoRepositoryDetail> detail;
        try {
            detail = mcp.findRepository(name, request.getLocalPort());
        } catch (RuntimeException e) {
            log.warn("웹 질문의 MCP 저장소 조회 실패: {}", e.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "MCP 저장소 정보를 가져오지 못했습니다.");
        }
        return detail.orElseThrow(() -> new ResponseStatusException(
            HttpStatus.NOT_FOUND, "ToolPick에서 저장소를 찾을 수 없습니다."));
    }

    public record Question(String question) {}
}
