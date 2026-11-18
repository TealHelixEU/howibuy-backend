package eu.tealhelix.howibuy.services.model;

import java.time.Instant;
import java.util.UUID;

import eu.tealhelix.common.types.Nullable;
import eu.tealhelix.howibuy.v1.types.ArchetypeProductId;
import eu.tealhelix.howibuy.v1.types.RetailerProductId;
import eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension;
import org.immutables.value.Value;

/**
 * An Alternative as a product assessment offered it to a user: what was scanned, what was offered in its place, why,
 * and when. A Feedback Key carries one, so that a vote on the Alternative can be stored with all of it although the
 * assessment itself stores nothing.
 */
@Value.Immutable
public interface AlternativeOffer {
	/**
	 * The product the user scanned.
	 */
	RetailerProductId getScannedProductId();

	/**
	 * The Reference Product, the archetype the scanned product was identified as.
	 */
	ArchetypeProductId getReferenceProductId();

	/**
	 * The archetype the Alternative stands for.
	 */
	ArchetypeProductId getAlternativeArchetypeId();

	/**
	 * The product of the Catalogue that stood for the Alternative's archetype.
	 */
	RetailerProductId getAlternativeProductId();

	/**
	 * The compass attempt the user's Weighting Profile came from, {@code null} when the scientific one stood in.
	 */
	@Nullable
	UUID getCompassAttemptId();

	/**
	 * When the assessment was made, to the second.
	 */
	Instant getAssessedAt();

	/**
	 * The degree of Substitutability of the Alternative: 5, 4 or 3.
	 */
	int getSubstitutability();

	/**
	 * The dimension the Alternative improves most on the Reference Product, the one its Explanation named.
	 */
	ScoredSustainabilityDimension getMostImprovedDimension();

	/**
	 * The scientific Overall Score of the Reference Product.
	 */
	double getReferenceOverallScore();

	/**
	 * The scientific Overall Score of the Alternative's archetype.
	 */
	double getAlternativeOverallScore();
}
