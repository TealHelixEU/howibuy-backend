package eu.tealhelix.howibuy.services.model;

import java.time.LocalDateTime;

import eu.tealhelix.catalogue.v1.types.CatalogueId;
import eu.tealhelix.catalogue.v1.types.ProductKey;
import eu.tealhelix.common.types.Nullable;
import eu.tealhelix.common.v1.types.UserId;
import org.immutables.value.Value;

/**
 * The first Feedback a user gives with a Feedback Key, as it is kept for research: with the offer the key was issued
 * for and the products' own keys.
 */
@Value.Immutable
public interface FeedbackOnAlternative {
	/**
	 * The user who voted, the one the key was issued to.
	 */
	UserId getUserId();

	/**
	 * The Catalogue the key was issued in.
	 */
	CatalogueId getCatalogueId();

	/**
	 * The content of the key the user voted with.
	 */
	FeedbackKeyContent getKey();

	/**
	 * The Retailer's key of the scanned product, {@code null} when the product left HowiBuy before the vote.
	 */
	@Nullable
	ProductKey getScannedProductKey();

	/**
	 * The Retailer's key of the Alternative's product, {@code null} when the product left HowiBuy before the vote.
	 */
	@Nullable
	ProductKey getAlternativeProductKey();

	Feedback getFeedback();

	/**
	 * When HowiBuy recorded the Feedback.
	 */
	LocalDateTime getRecordedAt();
}
