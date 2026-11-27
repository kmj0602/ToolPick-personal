package toolpick.backend.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

class GeminiClientRetryTest {

    private static final String GEMINI_URL =
        "https://generativelanguage.googleapis.com"
        + "/v1beta/models/gemini-3.5-flash-lite:generateContent";

    private MockRestServiceServer mockServer;
    private GeminiClient geminiClient;

    @BeforeEach
    void setUp() {
        // 실제 인터넷 요청 대신 테스트용 응답을 반환하도록 설정합니다.
        RestClient.Builder builder = RestClient.builder();

        mockServer = MockRestServiceServer.bindTo(builder).build();

        // 이 키는 테스트용 문자열이며 실제 Gemini 키가 아닙니다.
        geminiClient = new GeminiClient(
            "test-api-key",
            builder.build()
        );
    }

    @Test
    void serviceUnavailableThenSuccess_retriesAndReturnsText() {
        // 첫 번째 요청: 503 오류
        mockServer.expect(requestTo(GEMINI_URL))
            .andExpect(method(HttpMethod.POST))
            .andRespond(
                withStatus(HttpStatus.SERVICE_UNAVAILABLE)
            );

        // 두 번째 요청: 정상 응답
        mockServer.expect(requestTo(GEMINI_URL))
            .andExpect(method(HttpMethod.POST))
            .andRespond(
                withSuccess(
                    """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              {
                                "text": "테스트 분석 성공"
                              }
                            ]
                          }
                        }
                      ]
                    }
                    """,
                    MediaType.APPLICATION_JSON
                )
            );

        String result = geminiClient.generateText("테스트 프롬프트");

        assertEquals("테스트 분석 성공", result);

        // 예상한 요청 두 번이 실제로 발생했는지 확인합니다.
        mockServer.verify();
    }

    @Test
    void serviceUnavailableThreeTimes_throwsAfterThreeAttempts() {
        // 총 세 번의 요청에 모두 503을 반환합니다.
        for (int i = 0; i < 3; i++) {
            mockServer.expect(requestTo(GEMINI_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(
                    withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                );
        }

        assertThrows(
            HttpServerErrorException.ServiceUnavailable.class,
            () -> geminiClient.generateText("테스트 프롬프트")
        );

        // 예상한 요청 세 번이 모두 발생했는지 확인합니다.
        mockServer.verify();
    }

    @Test
    void publicQuestionsDoNotRetryServiceUnavailable() {
        mockServer.expect(requestTo(GEMINI_URL))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThrows(HttpServerErrorException.ServiceUnavailable.class,
            () -> geminiClient.generateTextOnce("공개 질문 테스트"));

        mockServer.verify();
    }

    @Test
    void tooManyRequests_doesNotRetry() {
        // 429 오류는 한 번만 반환하도록 설정합니다.
        mockServer.expect(requestTo(GEMINI_URL))
            .andExpect(method(HttpMethod.POST))
            .andRespond(
                withStatus(HttpStatus.TOO_MANY_REQUESTS)
            );

        assertThrows(
            HttpClientErrorException.TooManyRequests.class,
            () -> geminiClient.generateText("테스트 프롬프트")
        );

        // 추가 재시도 없이 한 번만 요청했는지 확인합니다.
        mockServer.verify();
    }
}
