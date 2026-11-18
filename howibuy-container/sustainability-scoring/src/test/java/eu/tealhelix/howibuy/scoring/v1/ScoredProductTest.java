package eu.tealhelix.howibuy.scoring.v1;

import static eu.tealhelix.howibuy.scoring.v1.ProductIndicatorsTestUtils.SOME_CATEGORY;
import static eu.tealhelix.howibuy.scoring.v1.ProductIndicatorsTestUtils.idOf;
import static eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension.ANIMAL_WELFARE;
import static eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension.ENVIRONMENT;
import static eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension.HEALTH;
import static eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension.SOCIO_ECONOMIC;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.Map;

import eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension;
import eu.tealhelix.howibuy.v1.types.WeightProfile;
import org.junit.jupiter.api.Test;

/**
 * The scores of the tests of ties are exact in binary (0.25, 0.5, 0.75), so that rises equal on paper are equal as
 * {@code double}s too: 0.3 − 0.1 and 0.5 − 0.3 are not.
 */
class ScoredProductTest {
	private static final WeightProfile SCIENTIFIC = ScientificWeights.profile();

	@Test
	void theDimensionThatRisesMostIsTheMostImproved() {
		var reference = scored("100", 0.1, 0.2, 0.3, 0.4);
		// Rises of 0.2, 0.5, 0.2 and 0.4.
		var alternative = scored("200", 0.3, 0.7, 0.5, 0.8);

		assertThat(alternative.mostImprovedDimensionOver(reference, SCIENTIFIC)).isEqualTo(ANIMAL_WELFARE);
	}

	@Test
	void aDimensionThatFallsFurtherThanAnyRisesIsNotTheMostImproved() {
		var reference = scored("100", 0.25, 0.25, 0.25, 1.0);
		// Rises of 0.25, 0.5 and 0.25, and a fall of 0.75.
		var alternative = scored("200", 0.5, 0.75, 0.5, 0.25);

		assertThat(alternative.mostImprovedDimensionOver(reference, SCIENTIFIC)).isEqualTo(ANIMAL_WELFARE);
	}

	@Test
	void theRisesAreNotWeighedByThePersonalProfile() {
		var reference = scored("100", 0.25, 0.25, 0.25, 0.25);
		// Rises of 0.25 and 0.5; weighed by the profile below, 0.25 and none.
		var alternative = scored("200", 0.5, 0.75, 0.25, 0.25);
		var personal = WeightProfileTestUtils.profile(Map.of(ENVIRONMENT, 1.0));

		assertThat(alternative.mostImprovedDimensionOver(reference, personal)).isEqualTo(ANIMAL_WELFARE);
	}

	@Test
	void ofEqualRisesTheOneThePersonalProfileWeighsMoreIsTheMostImproved() {
		var reference = scored("100", 0.25, 0.25, 0.25, 0.25);
		// Rises of 0.5 for the environment and the socio-economic dimension alike.
		var alternative = scored("200", 0.75, 0.25, 0.75, 0.25);
		var personal = WeightProfileTestUtils.profile(Map.of(ENVIRONMENT, 0.25, SOCIO_ECONOMIC, 0.75));

		assertThat(alternative.mostImprovedDimensionOver(reference, personal))
				.as("though ENVIRONMENT comes first both by name and as declared").isEqualTo(SOCIO_ECONOMIC);
	}

	@Test
	void ofEqualRisesWeighedEquallyTheFirstByNameIsTheMostImproved() {
		var reference = scored("100", 0.25, 0.25, 0.25, 0.25);
		// Rises of 0.25 for the environment and animal welfare alike.
		var alternative = scored("200", 0.5, 0.5, 0.25, 0.25);
		var personal = WeightProfileTestUtils.profile(Map.of(ENVIRONMENT, 0.5, ANIMAL_WELFARE, 0.5));

		assertThat(alternative.mostImprovedDimensionOver(reference, personal)).as("though ENVIRONMENT is declared first")
				.isEqualTo(ANIMAL_WELFARE);
	}

	@Test
	void ofEqualRisesUnderTheScientificProfileTheFirstByNameIsTheMostImproved() {
		var reference = scored("100", 0.25, 0.25, 0.25, 0.25);
		// Rises of 0.5 for the socio-economic dimension and health alike.
		var alternative = scored("200", 0.25, 0.25, 0.75, 0.75);

		assertThat(alternative.mostImprovedDimensionOver(reference, SCIENTIFIC)).as("though SOCIO_ECONOMIC is declared first")
				.isEqualTo(HEALTH);
	}

	private static ScoredProduct scored(String agbCode, double environment, double animalWelfare, double socioEconomic, double health) {
		var scores = new EnumMap<ScoredSustainabilityDimension, Double>(ScoredSustainabilityDimension.class);
		scores.put(ENVIRONMENT, environment);
		scores.put(ANIMAL_WELFARE, animalWelfare);
		scores.put(SOCIO_ECONOMIC, socioEconomic);
		scores.put(HEALTH, health);
		return new ScoredProduct(idOf(agbCode), SOME_CATEGORY, agbCode, scores);
	}
}
