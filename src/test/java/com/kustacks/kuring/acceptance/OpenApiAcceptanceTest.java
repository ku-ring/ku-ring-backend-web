package com.kustacks.kuring.acceptance;

import com.kustacks.kuring.support.IntegrationTestSupport;
import io.restassured.RestAssured;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.startsWith;

@TestPropertySource(properties = {
        "springdoc.api-docs.path=/api-docs",
        "springdoc.api-docs.version=OPENAPI_3_0"
})
class OpenApiAcceptanceTest extends IntegrationTestSupport {

    @Test
    void exposesVersionThreeDocumentWithClubApiAndAuthentication() {
        RestAssured.get("/api-docs")
                .then()
                .statusCode(200)
                .body("openapi", startsWith("3.0."))
                .body("paths", hasKey("/api/v2/clubs"))
                .body("components.securitySchemes", hasKey("JWT"));
    }
}
