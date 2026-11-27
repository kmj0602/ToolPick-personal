package toolpick.backend.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import toolpick.backend.integration.GeminiClient;

class PublicRankingQuestionControllerTest {
    private final GeminiClient gemini = mock(GeminiClient.class);
    private final PublicRankingQuestionController controller = new PublicRankingQuestionController(gemini);

    @Test
    void returnsOnlyTheNormalizedCategory() throws Exception {
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.generateTextOnce(anyString())).thenReturn(" Security\n");

        assertEquals(Map.of("category", "security"), controller.classify(request("이번 주 보안 도구 순위는?")));
        verify(gemini).generateTextOnce(contains("이번 주 보안 도구 순위는?"));
    }

    @Test
    void rejectsOversizedAndBlankQuestionsBeforeCallingGemini() {
        assertStatus(HttpStatus.BAD_REQUEST, "가".repeat(201));
        assertStatus(HttpStatus.BAD_REQUEST, "가".repeat(270));
        assertStatus(HttpStatus.BAD_REQUEST, " ");
        verifyNoInteractions(gemini);
    }

    @Test
    void rejectsUnsupportedAndInvalidModelResults() {
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.generateTextOnce(anyString())).thenReturn("unsupported", "security, data");

        assertStatus(HttpStatus.UNPROCESSABLE_CONTENT, "오늘 서울 날씨는?");
        assertStatus(HttpStatus.BAD_GATEWAY, "이상한 분류를 돌려주는 질문");
    }

    @Test
    void stopsAtTheProcessRequestLimit() throws Exception {
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.generateTextOnce(anyString())).thenReturn("all");

        for (int index = 0; index < 5; index++) {
            controller.classify(request("전체 주간 순위는?"));
        }
        assertStatus(HttpStatus.TOO_MANY_REQUESTS, "전체 주간 순위는?");
        verify(gemini, times(5)).generateTextOnce(anyString());
    }

    @Test
    void reportsUnavailableWithAnUnconfiguredKey() {
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, "전체 주간 순위는?");
    }

    private void assertStatus(HttpStatus expected, String question) {
        assertEquals(expected, assertThrows(ResponseStatusException.class,
            () -> controller.classify(request(question))).getStatusCode());
    }

    private MockHttpServletRequest request(String body) {
        var request = new MockHttpServletRequest();
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }
}
