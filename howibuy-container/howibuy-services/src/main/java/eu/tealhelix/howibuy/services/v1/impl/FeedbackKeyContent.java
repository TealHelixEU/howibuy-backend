package eu.tealhelix.howibuy.services.v1.impl;

import eu.tealhelix.howibuy.services.model.AlternativeOffer;

/**
 * What a Feedback Key holds: an id of its own and the offer it was issued for.
 *
 * @param id    The key's own id, drawn at random for every key. It is not unique on its own: a vote is identified by it
 *              together with the user and the offer's scanned and Alternative products
 * @param offer The Alternative the key was issued for
 */
public record FeedbackKeyContent(int id, AlternativeOffer offer) {
}
