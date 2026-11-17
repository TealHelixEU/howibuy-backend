package eu.tealhelix.howibuy.tests;

import java.time.Duration;

import eu.tealhelix.common.v1.types.UserId;
import eu.tealhelix.howibuy.jaxrs.authentication.jwt.TokenHelper;

/**
 * The user the application answers for a token, as the authentication of every request makes it out — the simplest
 * thing to ask of a token that is supposed to authenticate someone.
 */
public interface TokenUser {
	Duration TIMEOUT = Duration.ofSeconds(30);

	static UserId userId(TokenHelper tokenHelper, String accessToken) {
		return tokenHelper.processToken(accessToken).await().atMost(TIMEOUT).user().getId();
	}
}
