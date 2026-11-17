package eu.tealhelix.howibuy.services.model;

import eu.tealhelix.common.types.Nullable;
import eu.tealhelix.howibuy.v1.types.FeedbackVote;
import org.immutables.value.Value;

/**
 * A user's vote on an Alternative they were offered, with what they said of it.
 */
@Value.Immutable
public interface Feedback {
	FeedbackVote getVote();

	/**
	 * The user's own words on the Alternative, {@code null} when they gave none.
	 */
	@Nullable
	String getComment();
}
