package com.example.javaproject;

import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

/**
 * Runs the main user flows against the whole application on a random port with a real PostgreSQL
 * database, using real registration, login and JWTs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ScamReportEndToEndTest extends PostgresIntegrationTestBase {

    private static final String PASSWORD = "StrongPassword123!";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${local.server.port}")
    private int port;

    @Test
    void twoUsersReportingSameNumberCreatesPublicWarningAndSyncEntry() {
        String suffix = uniqueSuffix();
        String phoneNumber = randomPhoneNumber();
        String firstToken = registerAndLogin("first-" + suffix + "@example.test");
        String secondToken = registerAndLogin("second-" + suffix + "@example.test");

        submitReport(firstToken, phoneNumber);

        api().get("/api/v1/phone-numbers/{phoneNumber}/warning", phoneNumber)
                .then().statusCode(200)
                .body("warning", nullValue());
        authenticated(firstToken).get("/api/v1/reports/mine")
                .then().statusCode(200)
                .body("", hasSize(1))
                .body("[0].phoneNumber", equalTo(phoneNumber));
        api().get("/api/v1/warnings")
                .then().statusCode(200)
                .body("phoneNumber", not(hasItem(phoneNumber)));

        submitReport(secondToken, phoneNumber);

        api().get("/api/v1/warnings")
                .then().statusCode(200)
                .body(warningFor(phoneNumber) + ".status", equalTo("ACTIVE"));

        // Real servlet container: a raw '+' in the path must survive, and so must an encoded one.
        for (String encodedNumber : new String[] {phoneNumber, phoneNumber.replace("+", "%2B")}) {
            api().urlEncodingEnabled(false)
                    .get("/api/v1/phone-numbers/" + encodedNumber + "/warning")
                    .then().statusCode(200)
                    .body("phoneNumber", equalTo(phoneNumber))
                    .body("warning.status", equalTo("ACTIVE"));
        }

        api().get("/api/v1/sync/warnings")
                .then().statusCode(200)
                .body("syncTime", notNullValue())
                .body("items." + warningFor(phoneNumber) + ".status", equalTo("ACTIVE"));
    }

    @Test
    void acceptedDisputeWithdrawsWarningAndAppearsInIncrementalSync() {
        String suffix = uniqueSuffix();
        String phoneNumber = randomPhoneNumber();
        String firstToken = registerAndLogin("dispute-first-" + suffix + "@example.test");
        String secondToken = registerAndLogin("dispute-second-" + suffix + "@example.test");
        String moderatorEmail = "moderator-" + suffix + "@example.test";
        register(moderatorEmail);
        jdbcTemplate.update("UPDATE app_user SET role = 'MODERATOR' WHERE email = ?", moderatorEmail);
        String moderatorToken = login(moderatorEmail);

        submitReport(firstToken, phoneNumber);
        submitReport(secondToken, phoneNumber);
        long warningId = api().get("/api/v1/warnings")
                .then().statusCode(200)
                .extract().jsonPath().getLong(warningFor(phoneNumber) + ".id");

        long disputeId = authenticated(firstToken)
                .body("""
                        {"reason": "The number was reassigned and the warning is no longer accurate."}
                        """)
                .post("/api/v1/warnings/{warningId}/disputes", warningId)
                .then().statusCode(201)
                .body("status", equalTo("SUBMITTED"))
                .extract().jsonPath().getLong("id");

        authenticated(moderatorToken).get("/api/v1/moderation/disputes")
                .then().statusCode(200)
                .body("id", hasItem((int) disputeId));

        authenticated(firstToken)
                .body("""
                        {"decision": "ACCEPTED", "reviewComment": "A regular user tries to decide."}
                        """)
                .put("/api/v1/moderation/disputes/{disputeId}", disputeId)
                .then().statusCode(403)
                .body("code", equalTo("FORBIDDEN"));

        authenticated(moderatorToken)
                .body("""
                        {"decision": "ACCEPTED", "reviewComment": "The dispute was verified."}
                        """)
                .put("/api/v1/moderation/disputes/{disputeId}", disputeId)
                .then().statusCode(200)
                .body("status", equalTo("ACCEPTED"));

        api().get("/api/v1/warnings")
                .then().statusCode(200)
                .body("phoneNumber", not(hasItem(phoneNumber)));

        authenticated(firstToken).get("/api/v1/disputes/mine")
                .then().statusCode(200)
                .body("", hasSize(1))
                .body("[0].id", equalTo((int) disputeId))
                .body("[0].status", equalTo("ACCEPTED"))
                .body("[0].reviewComment", equalTo("The dispute was verified."));

        authenticated(moderatorToken).get("/api/v1/moderation/disputes?status=ACCEPTED")
                .then().statusCode(200)
                .body("id", hasItem((int) disputeId));
        authenticated(firstToken).get("/api/v1/moderation/disputes?status=ACCEPTED")
                .then().statusCode(403);

        api().get("/api/v1/sync/warnings?updatedAfter=1970-01-01T00:00:00Z")
                .then().statusCode(200)
                .body("items.find { it.id == " + warningId + " }.status", equalTo("WITHDRAWN"));
    }

    private RequestSpecification api() {
        return given().port(port).contentType(ContentType.JSON).accept(ContentType.JSON);
    }

    private RequestSpecification authenticated(String token) {
        return api().header("Authorization", "Bearer " + token);
    }

    private String registerAndLogin(String email) {
        register(email);
        return login(email);
    }

    private void register(String email) {
        api().body(credentials(email))
                .post("/api/v1/auth/register")
                .then().statusCode(201)
                .body("role", equalTo("USER"));
    }

    private String login(String email) {
        return api().body(credentials(email))
                .post("/api/v1/auth/login")
                .then().statusCode(200)
                .body("accessToken", not(empty()))
                .extract().path("accessToken");
    }

    private void submitReport(String token, String phoneNumber) {
        authenticated(token)
                .body("""
                        {
                          "phoneNumber": "%s",
                          "categoryCode": "POLICE",
                          "incidentDate": "2026-11-24",
                          "communicationChannel": "PHONE_CALL",
                          "description": "End-to-end test report"
                        }
                        """.formatted(phoneNumber))
                .post("/api/v1/reports")
                .then().statusCode(201)
                .body("phoneNumber", equalTo(phoneNumber))
                .body("categoryCode", equalTo("POLICE"));
    }

    private static String credentials(String email) {
        return """
                {"email": "%s", "password": "%s"}
                """.formatted(email, PASSWORD);
    }

    /** GPath expression selecting the warning of one phone number from a list of warnings. */
    private static String warningFor(String phoneNumber) {
        return "find { it.phoneNumber == '" + phoneNumber + "' }";
    }

    private static String uniqueSuffix() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static String randomPhoneNumber() {
        return "+372555" + ThreadLocalRandom.current().nextInt(10000, 100000);
    }
}
