package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;

import io.quarkus.test.junit.QuarkusTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

@QuarkusTest
class CvmFundsResourceTest {
    @Test
    void searchesFundsAndReturnsStrategy() throws Exception {
        given().queryParam("q", "schroder").get("/api/evaluation/cvm-funds")
                .then().statusCode(200).body("funds", hasSize(1))
                .body("funds[0].cnpj", equalTo("28.856.772/0001-49"))
                .body("funds[0].pontos", equalTo(588));
        var response = given().queryParam("cnpj", "28.856.772/0001-49").get("/api/evaluation/cvm-fund");
        response
                .then().statusCode(200)
                .body("name", equalTo("SCHRODER GAIA TS DIVERSIFIED FIM IE"))
                .body("returns", hasSize(586))
                .body("returns[0].date", equalTo("2022-09-23"));
        assertEquals(0.0014568295698278444,
                new ObjectMapper().readTree(response.asString()).path("returns").get(0).path("return").asDouble(), 1e-14);
    }

    @Test
    void validatesRequestsAndRouting() {
        given().queryParam("limit", 0).get("/api/evaluation/cvm-funds").then().statusCode(422)
                .body("detail[0].type", equalTo("greater_than_equal"));
        given().get("/api/evaluation/cvm-fund").then().statusCode(422)
                .body("detail[0].type", equalTo("missing"));
        given().queryParam("cnpj", "missing").get("/api/evaluation/cvm-fund").then().statusCode(404);
        given().redirects().follow(false).get("/api/evaluation/cvm-funds/").then().statusCode(307);
    }
}
