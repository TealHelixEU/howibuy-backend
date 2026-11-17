package eu.tealhelix.howibuy.sys;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.hamcrest.Matchers.equalTo;

import eu.tealhelix.common.test.quarkus.PostgresTestResource;
import io.quarkus.test.common.ResourceArg;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

/**
 * The pages of a retailer's e-shop call the service from the customer's browser, from origins the service is not told
 * of in advance. Every call carries its token in the {@code Authorization} header and the service uses no cookies, so
 * it answers any origin, and never tells the browser to send credentials along.
 */
@QuarkusTest
@WithTestResource(value = PostgresTestResource.class, initArgs = @ResourceArg(name = "contexts", value = "appdata"))
public class CrossOriginTest {
	private static final String E_SHOP_ORIGIN = "https://e-shop.example";

	/**
	 * A browser asks before it sends a call that carries a token, and sends the call only if the answer allows it.
	 */
	@Test
	void allowsAnyOriginToSendACallWithAToken() {
		given()
				.header("Origin", E_SHOP_ORIGIN)
				.header("Access-Control-Request-Method", "POST")
				.header("Access-Control-Request-Headers", "authorization,content-type")
				.when().options("/api/howibuy/v1/assessment/product/single")
				.then()
				.statusCode(200)
				.header("Access-Control-Allow-Origin", equalTo(E_SHOP_ORIGIN))
				.header("Access-Control-Allow-Credentials", equalTo("false"))
				.header("Access-Control-Allow-Methods", containsStringIgnoringCase("POST"))
				.header("Access-Control-Allow-Headers", containsStringIgnoringCase("authorization"));
	}

	@Test
	void letsAnyOriginReadTheAnswer() {
		given()
				.header("Origin", E_SHOP_ORIGIN)
				.accept("application/json")
				.when().get("/api/howibuy/v1/openapi")
				.then()
				.statusCode(200)
				.header("Access-Control-Allow-Origin", equalTo(E_SHOP_ORIGIN))
				.header("Access-Control-Allow-Credentials", equalTo("false"));
	}
}
