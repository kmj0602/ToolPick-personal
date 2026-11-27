package toolpick.backend.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import toolpick.backend.integration.GeminiClient;

@RestController
@Profile("deploy")
public class PublicRankingQuestionController {
    static final String PATH = "/api/public/ranking-intent";
    private static final int MAX_BODY_BYTES = RankingQuestionCategory.QUESTION_LIMIT * 4;
    private static final int REQUESTS_PER_MINUTE = 5;
    private static final long WINDOW_NANOS = Duration.ofMinutes(1).toNanos();

    private final GeminiClient gemini;
    private long windowStart = System.nanoTime();
    private int used;

    @Autowired
    public PublicRankingQuestionController(@Value("${TOOLPICK_PUBLIC_GEMINI_API_KEY:}") String apiKey) {
        this(GeminiClient.forPublicQuestions(apiKey));
    }

    PublicRankingQuestionController(GeminiClient gemini) {
        this.gemini = gemini;
    }

    @CrossOrigin(origins = "${TOOLPICK_PUBLIC_SITE_URL:https://toolpick-public.onrender.com}", methods = RequestMethod.POST)
    @PostMapping(path = PATH, consumes = MediaType.TEXT_PLAIN_VALUE)
    public Map<String, String> classify(HttpServletRequest request) throws IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "질문 본문이 너무 깁니다.");
        }
        String question = RankingQuestionCategory.validate(new String(body, StandardCharsets.UTF_8));
        if (!gemini.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "공개 AI 질문이 아직 활성화되지 않았습니다.");
        }
        if (!reserveModelRequest()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "잠시 후 다시 질문해 주세요.");
        }
        return Map.of("category", RankingQuestionCategory.classify(question, gemini::generateTextOnce));
    }

    private synchronized boolean reserveModelRequest() {
        long now = System.nanoTime();
        if (now - windowStart >= WINDOW_NANOS) {
            windowStart = now;
            used = 0;
        }
        if (used == REQUESTS_PER_MINUTE) return false;
        used++;
        return true;
    }
}
