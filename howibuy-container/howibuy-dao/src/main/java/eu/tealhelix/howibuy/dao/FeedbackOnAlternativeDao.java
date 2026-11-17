package eu.tealhelix.howibuy.dao;

import java.time.LocalDateTime;
import java.util.Optional;

import eu.tealhelix.common.dao.reactive.ReactivePersistenceContext;
import eu.tealhelix.common.dao.reactive.ReactivePersistenceTxContext;
import eu.tealhelix.common.v1.types.HasUserId;
import eu.tealhelix.howibuy.services.model.Feedback;
import eu.tealhelix.howibuy.services.model.FeedbackKeyContent;
import eu.tealhelix.howibuy.services.model.FeedbackOnAlternative;
import io.smallrye.mutiny.Uni;

/**
 * The Feedback users give with the Feedback Keys, one per user and key. A user's Feedback with a key is identified by
 * the user, the key's id and the scanned and Alternative products of the key's offer together, never by the key's id
 * alone.
 */
public interface FeedbackOnAlternativeDao {
	/**
	 * @param em     The persistence context
	 * @param userId The user
	 * @param key    The content of a Feedback Key
	 * @return The user's Feedback with the key; empty when the user has not voted with it
	 */
	Uni<Optional<Feedback>> findFeedback(ReactivePersistenceContext em, HasUserId userId, FeedbackKeyContent key);

	/**
	 * Store the first Feedback of a user with a Feedback Key.
	 *
	 * @param tx       The persistence context
	 * @param feedback The Feedback
	 * @return A {@code Uni} completing when the Feedback has been stored; a failure with
	 *         {@code EntityAlreadyExistsException} if the user has voted with the key already
	 */
	Uni<Void> store(ReactivePersistenceTxContext tx, FeedbackOnAlternative feedback);

	/**
	 * Replace the vote and the comment of the user's Feedback with a Feedback Key.
	 *
	 * @param tx        The persistence context
	 * @param userId    The user
	 * @param key       The content of the key
	 * @param feedback  The vote and the comment that replace those stored, a {@code null} comment included
	 * @param changedAt When HowiBuy recorded the change
	 * @return A {@code Uni} completing when the Feedback has been changed; a failure with {@code NotFoundException} if
	 *         the user has not voted with the key
	 */
	Uni<Void> changeFeedback(ReactivePersistenceTxContext tx, HasUserId userId, FeedbackKeyContent key, Feedback feedback, LocalDateTime changedAt);
}
