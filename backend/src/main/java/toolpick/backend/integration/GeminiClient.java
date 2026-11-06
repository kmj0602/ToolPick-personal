package toolpick.backend.integration;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class GeminiClient {

    private static final String GEMINI_URL =
        "https://generativelanguage.googleapis.com"
        + "/v1beta/models/gemini-3.5-flash-lite:generateContent";

    private final RestClient restClient;
    private final String apiKey;

    public GeminiClient(
        @Value("${GEMINI_API_KEY:}") String apiKey
    ) {
        this.restClient = RestClient.create();
        this.apiKey = apiKey;
    }

    /**
     * 전달받은 문장을 Gemini에 보내고 응답 텍스트를 반환합니다.
     */
    public String generateText(String prompt) {

        if (apiKey == null || apiKey.isBlank()) {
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

        @SuppressWarnings("unchecked")
        Map<String, Object> response = restClient.post()
            .uri(GEMINI_URL)
            .header("x-goog-api-key", apiKey)
            .contentType(MediaType.APPLICATION_JSON)
            .body(requestBody)
            .retrieve()
            .body(Map.class);

        return extractText(response);
    }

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