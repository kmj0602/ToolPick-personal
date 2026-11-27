package toolpick.backend.integration;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.beans.factory.annotation.Autowired;

@Component
public class GeminiClient {

    private static final Logger log =
        LoggerFactory.getLogger(GeminiClient.class);

    private static final String GEMINI_URL =
        "https://generativelanguage.googleapis.com"
        + "/v1beta/models/gemini-3.5-flash-lite:generateContent";

    // 최초 요청 1회 + 재시도 2회
    private static final int MAX_ATTEMPTS = 3;

    // 첫 번째 재시도까지 5초, 두 번째 재시도까지 10초 대기합니다.
    private static final long RETRY_DELAY_MILLIS = 5_000L;

    private final RestClient restClient;
    private final String apiKey;

    /**
     * 실제 애플리케이션에서 사용하는 생성자입니다.
     */
    @Autowired
    public GeminiClient(
        @Value("${GEMINI_API_KEY:}") String apiKey
    ) {
        this(apiKey, RestClient.create());
    }

    /**
     * 테스트에서 가짜 HTTP 응답을 연결하기 위한 생성자입니다.
     */
    GeminiClient(String apiKey, RestClient restClient) {
        this.apiKey = apiKey;
        this.restClient = restClient;
    }

    public static GeminiClient forPublicQuestions(String apiKey) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var requestFactory = new JdkClientHttpRequestFactory(http);
        requestFactory.setReadTimeout(Duration.ofSeconds(8));
        return new GeminiClient(apiKey, RestClient.builder().requestFactory(requestFactory).build());
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    /**
     * 전달받은 문장을 Gemini에 보내고 응답 텍스트를 반환합니다.
     *
     * Gemini가 503 Service Unavailable을 반환하면
     * 잠시 기다린 후 최대 2회 재시도합니다.
     */
    public String generateText(String prompt) {
        return generateText(prompt, MAX_ATTEMPTS);
    }

    public String generateTextOnce(String prompt) {
        return generateText(prompt, 1);
    }

    private String generateText(String prompt, int maxAttempts) {
        if (!isConfigured()) {
            throw new IllegalStateException(
                "GEMINI_API_KEY 환경변수가 설정되지 않았습니다."
            );
        }

        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException(
                "Gemini에 전달할 문장이 비어 있습니다."
            );
        }

        Map<String, Object> requestBody = Map.of(
            "contents",
            List.of(
                Map.of(
                    "parts",
                    List.of(
                        Map.of("text", prompt)
                    )
                )
            )
        );

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> response = restClient.post()
                    .uri(GEMINI_URL)
                    .header("x-goog-api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .retrieve()
                    .body(Map.class);

                return extractText(response);

            } catch (HttpServerErrorException.ServiceUnavailable e) {

                // 마지막 요청까지 실패하면 기존 배치 실패 처리에 전달합니다.
                if (attempt == maxAttempts) {
                    log.error(
                        "Gemini 503 오류: 총 {}회 요청했지만 복구되지 않았습니다.",
                        maxAttempts
                    );
                    throw e;
                }

                // 첫 번째 오류 후 5초, 두 번째 오류 후 10초 대기합니다.
                long delayMillis = attempt * RETRY_DELAY_MILLIS;

                log.warn(
                    "Gemini 503 오류: {}초 후 재시도합니다. 현재 시도={}/{}",
                    delayMillis / 1_000,
                    attempt,
                    maxAttempts
                );

                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException interrupted) {
                    // 스레드의 중단 상태를 복원하고 작업을 종료합니다.
                    Thread.currentThread().interrupt();

                    throw new IllegalStateException(
                        "Gemini 재시도 대기 중 작업이 중단되었습니다.",
                        interrupted
                    );
                }
            }
        }

        // 반복문이 정상적으로 종료되는 경우에는 도달하지 않습니다.
        throw new IllegalStateException(
            "Gemini 요청이 예상과 다르게 종료되었습니다."
        );
    }

    /**
     * Gemini 응답에서 텍스트를 추출합니다.
     */
    private String extractText(Map<String, Object> response) {

        if (response == null) {
            throw new IllegalStateException(
                "Gemini API 응답이 비어 있습니다."
            );
        }

        Object candidatesValue = response.get("candidates");

        if (!(candidatesValue instanceof List<?> candidates)
            || candidates.isEmpty()
            || !(candidates.get(0) instanceof Map<?, ?> candidate)) {
            throw new IllegalStateException(
                "Gemini 응답에서 결과를 찾을 수 없습니다."
            );
        }

        Object contentValue = candidate.get("content");

        if (!(contentValue instanceof Map<?, ?> content)) {
            throw new IllegalStateException(
                "Gemini 응답에서 content를 찾을 수 없습니다."
            );
        }

        Object partsValue = content.get("parts");

        if (!(partsValue instanceof List<?> parts)) {
            throw new IllegalStateException(
                "Gemini 응답에서 parts를 찾을 수 없습니다."
            );
        }

        for (Object part : parts) {
            if (part instanceof Map<?, ?> partMap
                && partMap.get("text") instanceof String text
                && !text.isBlank()) {
                return text;
            }
        }

        throw new IllegalStateException(
            "Gemini 응답에서 텍스트를 찾을 수 없습니다."
        );
    }
}
