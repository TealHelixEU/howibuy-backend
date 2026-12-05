package eu.tealhelix.catalogue.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import eu.tealhelix.catalogue.test.quarkus.WithCatalogueDb;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.Test;

/**
 * The health endpoints tell the platform running the Ingestion, without a token, whether it is alive and whether it can
 * serve, which it cannot without its database.
 */
@QuarkusTest
@WithCatalogueDb
class HealthTest {
	@Test
	void isAlive() {
		JsonPath health = given()
				.accept("application/json")
				.when().get("/q/health/live")
				.then()
				.statusCode(200)
				.extract().jsonPath();

		assertThat(health.getString("status")).isEqualTo("UP");
	}

	@Test
	void isReadyWhenItReachesItsDatabase() {
		JsonPath health = given()
				.accept("application/json")
				.when().get("/q/health/ready")
				.then()
				.statusCode(200)
				.extract().jsonPath();

		assertThat(health.getString("status")).isEqualTo("UP");
		assertThat(health.getList("checks.name", String.class))
				.as("the checks of the JDBC connections of Liquibase and of the reactive ones of Hibernate")
				.contains("Database connections health check", "Reactive datasource connections health check");
	}
}
