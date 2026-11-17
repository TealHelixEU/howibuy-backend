package eu.tealhelix.howibuy.dao;

import java.util.List;
import java.util.Map;
import java.util.Set;

import eu.tealhelix.catalogue.v1.model.ProductChange;
import eu.tealhelix.catalogue.v1.types.ProductKey;
import eu.tealhelix.common.dao.reactive.ReactivePersistenceContext;
import eu.tealhelix.common.dao.reactive.ReactivePersistenceTxContext;
import eu.tealhelix.howibuy.v1.types.RetailerProductId;
import io.smallrye.mutiny.Uni;

public interface RetailerProductDao {
	/**
	 * Make each Retailer Product exactly what its change describes: create or update it, its names and its Listings, so
	 * that the names and Listings the change does not carry are deleted, or delete the product if the change says it was
	 * removed. Applying the same changes again leaves the same state.
	 *
	 * @param tx      The persistence context
	 * @param changes The changes, applied in their order
	 * @return A {@code Uni} completing when the changes have been applied
	 */
	Uni<Void> apply(ReactivePersistenceTxContext tx, List<ProductChange> changes);

	/**
	 * @param em         The persistence context
	 * @param productIds The Retailer Products
	 * @return The Retailer's key of each of the products that exist, by its id; the products that do not exist are
	 *         missing from it
	 */
	Uni<Map<RetailerProductId, ProductKey>> findProductKeys(ReactivePersistenceContext em, Set<RetailerProductId> productIds);
}
