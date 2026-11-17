package eu.tealhelix.howibuy.services.v1.impl;

import eu.tealhelix.howibuy.v1.model.ListedProduct;
import eu.tealhelix.howibuy.v1.types.RetailerProductId;

/**
 * A product of a Catalogue as the user is shown it, and the Retailer Product it is, which the user is not shown.
 */
public record ListedProductAndId(RetailerProductId retailerProductId, ListedProduct product) {
}
