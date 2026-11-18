package eu.tealhelix.howibuy.scoring.v1;

import java.util.Comparator;
import java.util.Map;
import java.util.stream.Stream;

import eu.tealhelix.howibuy.v1.types.ArchetypeCategoryId;
import eu.tealhelix.howibuy.v1.types.ArchetypeProductId;
import eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension;
import eu.tealhelix.howibuy.v1.types.WeightProfile;

/**
 * An archetype product with each of its four dimensions normalised against every archetype product that has a
 * Nutri-Score, so that the scores are comparable with each other and with every other product's, and higher always
 * means more sustainable.
 * <p>
 * The overall score is deliberately not a field: it depends on a weighting profile, and every product carries at
 * least two — the scientific one and the user's.
 */
public record ScoredProduct(
		ArchetypeProductId productId,
		ArchetypeCategoryId categoryId,
		String agbCode,
		Map<ScoredSustainabilityDimension, Double> normalisedScores) {

	/**
	 * The four normalised scores combined under the given profile's dimension weights.
	 */
	public double overallScore(WeightProfile profile) {
		double overall = 0.0;
		for (var dimension : ScoredSustainabilityDimension.values()) {
			overall += profile.getDimensionWeights().get(dimension) * normalisedScores.get(dimension);
		}
		return overall;
	}

	/**
	 * The dimension whose normalised score rises most from the reference product's to this one's, the rises weighed by
	 * no profile. Of two that rise equally, the one the personal profile weighs more; of two weighed equally as well,
	 * the first by name, which is not the order the dimensions are declared in. The rises are compared as they are
	 * computed, so of two equal in decimal but not in their last bit, the larger wins.
	 *
	 * @param reference       The product this one is offered in place of
	 * @param personalProfile The user's Weighting Profile, which settles equal rises only
	 */
	public ScoredSustainabilityDimension mostImprovedDimensionOver(ScoredProduct reference, WeightProfile personalProfile) {
		Comparator<ScoredSustainabilityDimension> byRise =
				Comparator.comparingDouble(dimension -> normalisedScores.get(dimension) - reference.normalisedScores.get(dimension));
		return Stream.of(ScoredSustainabilityDimension.values())
				.max(byRise
						.thenComparingDouble(dimension -> personalProfile.getDimensionWeights().get(dimension))
						.thenComparing(ScoredSustainabilityDimension::name, Comparator.reverseOrder()))
				.orElseThrow();
	}
}
