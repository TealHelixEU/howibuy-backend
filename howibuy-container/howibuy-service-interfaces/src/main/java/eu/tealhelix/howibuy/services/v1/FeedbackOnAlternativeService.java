package eu.tealhelix.howibuy.services.v1;

import eu.tealhelix.catalogue.v1.types.CatalogueId;
import eu.tealhelix.common.types.Nullable;
import eu.tealhelix.common.v1.model.User;
import eu.tealhelix.howibuy.v1.types.FeedbackVote;
import io.smallrye.mutiny.Uni;

/**
 * Records the Feedback users give on the Alternatives they are offered.
 */
public interface FeedbackOnAlternativeService {
	/**
	 * The longest comment a Feedback takes, in UTF-16 code units, as a browser counts the length of a text.
	 */
	int MAX_COMMENT_LENGTH = 1000;

	/**
	 * Record a user's Feedback on an Alternative, given with the Feedback Key the Alternative was offered with. A user has
	 * one Feedback with a key, and the latest call with it wins, vote and comment together: a call without a comment
	 * removes the one an earlier call with the key left, and a call that repeats the Feedback changes nothing.
	 *
	 * @param user        The user who votes
	 * @param catalogueId The Catalogue of the user's token
	 * @param feedbackKey The Feedback Key of the Alternative
	 * @param vote        The vote
	 * @param comment     What the user said of the Alternative; {@code null} or blank when they said nothing
	 * @return A {@code Uni} completing when the Feedback has been recorded
	 * @throws eu.tealhelix.common.types.authorization.NotAuthorizedException     for a user who is not a person, or a key
	 *                                                                           not issued to the user in the Catalogue
	 * @throws eu.tealhelix.common.types.validation.RequiredInputMissingException without the key or the vote
	 * @throws eu.tealhelix.common.types.validation.BadInputValueException       with a comment longer than
	 *                                                                           {@link #MAX_COMMENT_LENGTH}, or a key that
	 *                                                                           is malformed or has expired
	 */
	Uni<Void> recordFeedback(User user, CatalogueId catalogueId, String feedbackKey, FeedbackVote vote, @Nullable String comment);
}
