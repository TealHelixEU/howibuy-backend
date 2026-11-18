package eu.tealhelix.howibuy.scoring.v1;

import eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension;

/**
 * An Archetype Product drawn from the Pool of one degree of Substitutability, to be offered in place of the Reference
 * Product.
 *
 * @param product               The Archetype Product drawn
 * @param substitutability      The degree of Substitutability of its category for the Reference Product's
 * @param mostImprovedDimension The dimension in which it improves most on the Reference Product, as
 *                              {@link ScoredProduct#mostImprovedDimensionOver} answers under the user's Weighting
 *                              Profile
 */
public record Alternative(ScoredProduct product, short substitutability, ScoredSustainabilityDimension mostImprovedDimension) {
}
