package eu.tealhelix.howibuy.jaxrs.v1.assessment;

import static eu.tealhelix.howibuy.services.v1.FeedbackOnAlternativeService.MAX_COMMENT_LENGTH;

import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * @param vote The name of a {@code FeedbackVote}, which the resource converts, so that an unknown one is refused naming
 *             the input
 */
@Schema(description = "A user's vote on an alternative an assessment offered them, sent with the Feedback Key the alternative came with.")
public record FeedbackOnAlternativeRequest(
		@Schema(description = "The `feedbackKey` of the alternative, exactly as the assessment answered it.")
		String feedbackKey,
		@Schema(type = SchemaType.STRING, enumeration = {"USEFUL", "NOT_USEFUL"},
				description = "What the user said of the alternative. `USEFUL` — it is relevant to them and fits their sustainability priorities. `NOT_USEFUL` — it is not.")
		String vote,
		@Schema(description = "What the user said of the alternative, optional; a blank one counts as none. At most " + MAX_COMMENT_LENGTH
				+ " characters, counted as JavaScript's `String.length` counts them. Send it with every request for the key: a request without it removes the comment an earlier one left.")
		String comment
) {
}
