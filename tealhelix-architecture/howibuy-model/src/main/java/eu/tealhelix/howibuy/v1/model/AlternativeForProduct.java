package eu.tealhelix.howibuy.v1.model;

import eu.tealhelix.common.types.Nullable;
import eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension;
import org.immutables.value.Value;

/**
 * An Alternative: what to buy in place of the Reference Product.
 */
@Value.Immutable
public interface AlternativeForProduct {
	/**
	 * The Archetype Product drawn from the Pool of its degree of Substitutability.
	 */
	RecommendedArchetype getArchetype();

	/**
	 * The degree of Substitutability of the Archetype Product's category for the Reference Product's: 5, 4 or 3, the
	 * higher the more readily it stands in. An assessment offers one Alternative at each degree at most, the closest
	 * first.
	 */
	int getSubstitutability();

	/**
	 * The scientific Overall Score of the Archetype Product, which is always higher than the Reference Product's. The
	 * draw favours the user's own weights without requiring them to improve, so it is the scientific score that says how
	 * much better the Alternative is.
	 */
	double getOverallScore();

	/**
	 * The Most Improved Dimension: the dimension in which the Archetype Product improves most on the Reference Product,
	 * the one whose normalised score rises most. Of two that rise equally, the one the user's compass weighs more, then
	 * the first by name.
	 */
	ScoredSustainabilityDimension getMostImprovedDimension();

	/**
	 * The Explanation: a short sentence naming the Most Improved Dimension to the user, in the language of the
	 * assessment, English where there is no translation.
	 */
	String getExplanation();

	/**
	 * The product of the user's Catalogue that stands for the Archetype Product.
	 */
	@Nullable
	ListedProduct getProduct();

	/**
	 * The Feedback Key the retailer sends back with the user's vote on the Alternative, set when the Alternative has a
	 * product.
	 */
	@Nullable
	String getFeedbackKey();
}
