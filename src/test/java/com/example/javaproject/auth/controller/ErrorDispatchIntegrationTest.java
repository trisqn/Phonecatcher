package com.example.javaproject.auth.controller;

import com.example.javaproject.PostgresIntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs against a real servlet container because MockMvc does not forward errors to {@code /error}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ErrorDispatchIntegrationTest extends PostgresIntegrationTestBase {

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int port;

    @Test
    void unsupportedContentTypeForAnonymousCallerReturnsUnsupportedMediaTypeInsteadOfUnauthorized()
            throws Exception {
        HttpResponse<String> response = post("/api/v1/auth/register", "text/plain", "hello");

        assertThat(response.statusCode()).isEqualTo(415);
        assertThat(response.body()).contains("UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void malformedJsonForAnonymousCallerReturnsBadRequest() throws Exception {
        HttpResponse<String> response = post("/api/v1/auth/register", "application/json", "{\"email\": ");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("MALFORMED_REQUEST");
    }

    @Test
    void unknownPathWithoutTokenReturnsUnauthorizedWithoutInternalDetails() throws Exception {
        HttpResponse<String> response = post("/api/v1/auth/does-not-exist", "application/json", "{}");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).doesNotContain("timestamp", "path", "trace");
    }

    @Test
    void protectedEndpointWithoutTokenStillReturnsUnauthorized() throws Exception {
        HttpResponse<String> response = post("/api/v1/reports", "application/json", "{}");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).contains("\"code\":\"UNAUTHORIZED\"");
    }

    private HttpResponse<String> post(String path, String contentType, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
