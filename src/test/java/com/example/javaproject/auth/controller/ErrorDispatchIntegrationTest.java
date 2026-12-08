package com.example.javaproject.auth.controller;

import com.example.javaproject.PostgresIntegrationTestBase;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

/**
 * Runs against a real servlet container because MockMvc does not forward errors to {@code /error}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ErrorDispatchIntegrationTest extends PostgresIntegrationTestBase {

    @Value("${local.server.port}")
    private int port;

    @Test
    void unsupportedContentTypeForAnonymousCallerReturnsUnsupportedMediaTypeInsteadOfUnauthorized() {
        anonymous().contentType(ContentType.TEXT).body("hello")
                .post("/api/v1/auth/register")
                .then().statusCode(415)
                .body("code", equalTo("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void malformedJsonForAnonymousCallerReturnsBadRequest() {
        anonymous().contentType(ContentType.JSON).body("{\"email\": ")
                .post("/api/v1/auth/register")
                .then().statusCode(400)
                .body("code", equalTo("MALFORMED_REQUEST"));
    }

    @Test
    void unknownPathWithoutTokenReturnsUnauthorizedWithoutInternalDetails() {
        anonymous().contentType(ContentType.JSON).body("{}")
                .post("/api/v1/auth/does-not-exist")
                .then().statusCode(401)
                .body(not(containsString("timestamp")))
                .body(not(containsString("trace")))
                .body(not(containsString("\"path\"")));
    }

    @Test
    void protectedEndpointWithoutTokenStillReturnsUnauthorized() {
        anonymous().contentType(ContentType.JSON).body("{}")
                .post("/api/v1/reports")
                .then().statusCode(401)
                .body("code", equalTo("UNAUTHORIZED"));
    }

    private RequestSpecification anonymous() {
        return given().port(port);
    }
}
