package eu.tealhelix.howibuy.services.v1.impl;

import static eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension.SOCIO_ECONOMIC;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.GeneralSecurityException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import eu.tealhelix.catalogue.v1.types.CatalogueId;
import eu.tealhelix.catalogue.v1.types.impl.CatalogueIdImpl;
import eu.tealhelix.common.services.generic.DateTimeService;
import eu.tealhelix.common.types.authorization.NotAuthorizedException;
import eu.tealhelix.common.types.validation.BadInputValueException;
import eu.tealhelix.common.v1.types.UserId;
import eu.tealhelix.common.v1.types.impl.UserIdImpl;
import eu.tealhelix.howibuy.services.model.AlternativeOffer;
import eu.tealhelix.howibuy.services.model.ImmutableAlternativeOffer;
import eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension;
import eu.tealhelix.howibuy.v1.types.impl.ArchetypeProductIdImpl;
import eu.tealhelix.howibuy.v1.types.impl.RetailerProductIdImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Signing an offered Alternative into a Feedback Key and reading it back, with a clock that stands still.
 */
class FeedbackKeyServiceTest {
	/** A 256-bit secret, base64url; only ever used by this test. */
	private static final String SECRET = "fEmygjS17Y7InNY7BIN6g4hq1VqmqLkIfuNWZ3bPkso";
	private static final long VALIDITY_IN_SECONDS = 86400;
	/** The decoded scores differ from the ones signed by at most half a step of 1/65535. */
	private static final double SCORE_TOLERANCE = 0.00001;

	private static final UserId USER = new UserIdImpl("2e788895-0503-4777-a7bd-24e5d61db5b1");
	private static final UserId OTHER_USER = new UserIdImpl("2e788895-0503-4777-a7bd-24e5d61db5b2");
	private static final CatalogueId CATALOGUE = new CatalogueIdImpl("test-gr");
	private static final CatalogueId OTHER_CATALOGUE = new CatalogueIdImpl("test-cy");
	private static final UUID ATTEMPT = UUID.fromString("7c1f0e9a-3b2d-4e5f-8a6b-9c0d1e2f3a4b");
	private static final Instant ASSESSED_AT = Instant.parse("2026-11-17T10:15:30Z");
	private static final AlternativeOffer OFFER = ImmutableAlternativeOffer.builder()
			.scannedProductId(new RetailerProductIdImpl("11111111-1111-1111-1111-111111111111"))
			.referenceProductId(new ArchetypeProductIdImpl("22222222-2222-2222-2222-222222222222"))
			.alternativeArchetypeId(new ArchetypeProductIdImpl("33333333-3333-3333-3333-333333333333"))
			.alternativeProductId(new RetailerProductIdImpl("44444444-4444-4444-4444-444444444444"))
			.compassAttemptId(ATTEMPT)
			.assessedAt(ASSESSED_AT)
			.substitutability(4)
			.mostImprovedDimension(SOCIO_ECONOMIC)
			.referenceOverallScore(0.612374)
			.alternativeOverallScore(0.834119)
			.build();

	private final StoppedClock clock = new StoppedClock();

	private FeedbackKeyService sut;

	@BeforeEach
	void setUp() {
		clock.stopAt(ASSESSED_AT);
		sut = new FeedbackKeyService(clock, SECRET, VALIDITY_IN_SECONDS);
	}

	@Test
	void everyFieldOfTheOfferSurvivesIssueAndOpen() {
		var offer = sut.open(USER, CATALOGUE, sut.issue(USER, CATALOGUE, OFFER)).offer();

		assertEquals(OFFER.getScannedProductId(), offer.getScannedProductId());
		assertEquals(OFFER.getReferenceProductId(), offer.getReferenceProductId());
		assertEquals(OFFER.getAlternativeArchetypeId(), offer.getAlternativeArchetypeId());
		assertEquals(OFFER.getAlternativeProductId(), offer.getAlternativeProductId());
		assertEquals(ATTEMPT, offer.getCompassAttemptId());
		assertEquals(ASSESSED_AT, offer.getAssessedAt());
		assertEquals(4, offer.getSubstitutability());
		assertEquals(SOCIO_ECONOMIC, offer.getMostImprovedDimension());
		assertEquals(0.612374, offer.getReferenceOverallScore(), SCORE_TOLERANCE);
		assertEquals(0.834119, offer.getAlternativeOverallScore(), SCORE_TOLERANCE);
	}

	@Test
	void anOfferMadeWithTheScientificWeightingNamesNoAttempt() {
		var offer = sut.open(USER, CATALOGUE, sut.issue(USER, CATALOGUE, ImmutableAlternativeOffer.copyOf(OFFER).withCompassAttemptId(null))).offer();

		assertNull(offer.getCompassAttemptId());
	}

	@Test
	void scoresOfZeroAndOneSurviveExactly() {
		var offer = sut.open(USER, CATALOGUE, sut.issue(USER, CATALOGUE, ImmutableAlternativeOffer.copyOf(OFFER)
				.withReferenceOverallScore(0.0)
				.withAlternativeOverallScore(1.0))).offer();

		assertEquals(0.0, offer.getReferenceOverallScore());
		assertEquals(1.0, offer.getAlternativeOverallScore());
	}

	@ParameterizedTest
	@ValueSource(doubles = {-0.0001, 1.0001, Double.NaN})
	void aScoreOutsideZeroToOneIsRefusedAtIssue(double score) {
		assertThrows(IllegalArgumentException.class, () -> sut.issue(USER, CATALOGUE, ImmutableAlternativeOffer.copyOf(OFFER).withReferenceOverallScore(score)));
		assertThrows(IllegalArgumentException.class, () -> sut.issue(USER, CATALOGUE, ImmutableAlternativeOffer.copyOf(OFFER).withAlternativeOverallScore(score)));
	}

	/**
	 * The Substitutability and the Most Improved Dimension share a byte, so every dimension is tried with every degree.
	 */
	@ParameterizedTest
	@MethodSource("everyDimensionAtEveryDegree")
	void everyMostImprovedDimensionSurvivesIssueAndOpenWithEverySubstitutability(ScoredSustainabilityDimension dimension, int substitutability) {
		var offer = sut.open(USER, CATALOGUE, sut.issue(USER, CATALOGUE, ImmutableAlternativeOffer.copyOf(OFFER)
				.withSubstitutability(substitutability)
				.withMostImprovedDimension(dimension))).offer();

		assertEquals(substitutability, offer.getSubstitutability());
		assertEquals(dimension, offer.getMostImprovedDimension());
	}

	static Stream<Arguments> everyDimensionAtEveryDegree() {
		return Stream.of(ScoredSustainabilityDimension.values())
				.flatMap(dimension -> IntStream.of(5, 4, 3).mapToObj(substitutability -> Arguments.of(dimension, substitutability)));
	}

	/**
	 * Byte 89 holds the Substitutability in its high nibble and the code of the Most Improved Dimension in its low one,
	 * so that a hex dump reads both. The codes are those of the format, whatever the order of the enum.
	 */
	@ParameterizedTest
	@CsvSource({
			"ENVIRONMENT,    0x51",
			"ANIMAL_WELFARE, 0x52",
			"SOCIO_ECONOMIC, 0x53",
			"HEALTH,         0x54",
	})
	void byte89HoldsTheSubstitutabilityAndTheCodeOfTheMostImprovedDimension(ScoredSustainabilityDimension dimension, int expected) {
		var bytes = Base64.getUrlDecoder().decode(sut.issue(USER, CATALOGUE, ImmutableAlternativeOffer.copyOf(OFFER)
				.withSubstitutability(5)
				.withMostImprovedDimension(dimension)));

		assertEquals((byte) expected, bytes[89]);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 15})
	void aSubstitutabilityThatFitsFourBitsSurvives(int substitutability) {
		var offer = sut.open(USER, CATALOGUE, sut.issue(USER, CATALOGUE, ImmutableAlternativeOffer.copyOf(OFFER).withSubstitutability(substitutability))).offer();

		assertEquals(substitutability, offer.getSubstitutability());
		assertEquals(SOCIO_ECONOMIC, offer.getMostImprovedDimension());
	}

	@ParameterizedTest
	@ValueSource(ints = {-1, 16})
	void aSubstitutabilityThatDoesNotFitFourBitsIsRefusedAtIssue(int substitutability) {
		assertThrows(IllegalArgumentException.class, () -> sut.issue(USER, CATALOGUE, ImmutableAlternativeOffer.copyOf(OFFER).withSubstitutability(substitutability)));
	}

	/**
	 * Only HowiBuy signs keys, so an unknown dimension under a valid signature is a bug of HowiBuy, not the caller's
	 * mistake. The test signs the changed key again with its own secret.
	 */
	@ParameterizedTest
	@ValueSource(ints = {0, 5})
	void aSignedKeyThatNamesNoKnownDimensionFailsAsABugOfHowiBuy(int code) throws GeneralSecurityException {
		var bytes = Base64.getUrlDecoder().decode(sut.issue(USER, CATALOGUE, OFFER));
		bytes[89] = (byte) (bytes[89] & 0xF0 | code);
		signAgain(bytes, USER, CATALOGUE);
		var key = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

		var e = assertThrows(IllegalStateException.class, () -> sut.open(USER, CATALOGUE, key));

		assertTrue(e.getMessage().endsWith("no known Most Improved Dimension, code: " + code), e.getMessage());
	}

	/**
	 * The time is an unsigned 32-bit number of seconds, which a signed one would turn negative in 2038.
	 */
	@Test
	void anAssessmentTimeAfter2038Survives() {
		var later = Instant.parse("2100-01-01T00:00:00Z");
		clock.stopAt(later);

		var offer = sut.open(USER, CATALOGUE, sut.issue(USER, CATALOGUE, ImmutableAlternativeOffer.copyOf(OFFER).withAssessedAt(later))).offer();

		assertEquals(later, offer.getAssessedAt());
	}

	@Test
	void theKeyIs147CharactersOfTheBase64urlAlphabet() {
		var key = sut.issue(USER, CATALOGUE, OFFER);

		assertTrue(key.matches("[A-Za-z0-9_-]{147}"), key);
	}

	@Test
	void twoKeysIssuedForTheSameOfferHaveDifferentIds() {
		var first = sut.open(USER, CATALOGUE, sut.issue(USER, CATALOGUE, OFFER));
		var second = sut.open(USER, CATALOGUE, sut.issue(USER, CATALOGUE, OFFER));

		assertNotEquals(first.id(), second.id());
		assertEquals(first.offer(), second.offer());
	}

	/**
	 * A changed version is a key of an unknown format, refused before its signature is checked; any other byte changed,
	 * the signature does not verify.
	 */
	@Test
	void aKeyWithAnyByteChangedIsRefused() {
		var bytes = Base64.getUrlDecoder().decode(sut.issue(USER, CATALOGUE, OFFER));

		for (int i = 0; i < bytes.length; i++) {
			var changed = bytes.clone();
			changed[i] ^= 0x01;
			var key = Base64.getUrlEncoder().withoutPadding().encodeToString(changed);
			var expected = i == 0 ? BadInputValueException.class : NotAuthorizedException.class;

			assertThrows(expected, () -> sut.open(USER, CATALOGUE, key), "byte " + i);
		}
	}

	@Test
	void aKeyIssuedToAnotherUserIsRefused() {
		var key = sut.issue(OTHER_USER, CATALOGUE, OFFER);

		assertThrows(NotAuthorizedException.class, () -> sut.open(USER, CATALOGUE, key));
	}

	@Test
	void aKeyIssuedInAnotherCatalogueIsRefused() {
		var key = sut.issue(USER, OTHER_CATALOGUE, OFFER);

		assertThrows(NotAuthorizedException.class, () -> sut.open(USER, CATALOGUE, key));
	}

	@Test
	void aKeyIsAcceptedUntilItsValidityHasPassedSinceTheAssessment() {
		var key = sut.issue(USER, CATALOGUE, OFFER);

		clock.stopAt(ASSESSED_AT.plusSeconds(VALIDITY_IN_SECONDS));
		assertEquals(ASSESSED_AT, sut.open(USER, CATALOGUE, key).offer().getAssessedAt());

		clock.stopAt(ASSESSED_AT.plusSeconds(VALIDITY_IN_SECONDS + 1));
		var e = assertThrows(BadInputValueException.class, () -> sut.open(USER, CATALOGUE, key));
		assertEquals("feedbackKey", e.getInputName());
	}

	@ParameterizedTest
	@ValueSource(strings = {"not a key", "!!!!", ""})
	void aKeyThatIsNotBase64urlIsRefused(String key) {
		var e = assertThrows(BadInputValueException.class, () -> sut.open(USER, CATALOGUE, key));

		assertEquals("feedbackKey", e.getInputName());
	}

	@Test
	void aKeyTooShortIsRefused() {
		var key = sut.issue(USER, CATALOGUE, OFFER).substring(0, 146);

		var e = assertThrows(BadInputValueException.class, () -> sut.open(USER, CATALOGUE, key));

		assertEquals("feedbackKey", e.getInputName());
	}

	@Test
	void aKeyTooLongIsRefused() {
		var key = sut.issue(USER, CATALOGUE, OFFER) + "AAAA";

		var e = assertThrows(BadInputValueException.class, () -> sut.open(USER, CATALOGUE, key));

		assertEquals("feedbackKey", e.getInputName());
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"",
			"c2hvcnQ",
			// 31 bytes
			"fEmygjS17Y7InNY7BIN6g4hq1VqmqLkIfuNWZ3bPkw",
			"not base64url!"})
	void aSecretOfFewerThan32BytesOrNotBase64urlIsRefused(String secret) {
		assertThrows(IllegalArgumentException.class, () -> new FeedbackKeyService(clock, secret, VALIDITY_IN_SECONDS));
	}

	/**
	 * Signs the first 94 bytes of a key into its last 16 as {@link FeedbackKeyService} does, with the test's secret.
	 */
	private static void signAgain(byte[] key, UserId userId, CatalogueId catalogueId) throws GeneralSecurityException {
		var mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(Base64.getUrlDecoder().decode(SECRET), "HmacSHA256"));
		mac.update(key, 0, 94);
		mac.update(userId.asString().getBytes(UTF_8));
		mac.update((byte) 0);
		mac.update(catalogueId.asString().getBytes(UTF_8));
		mac.update((byte) 0);
		System.arraycopy(mac.doFinal(), 0, key, 94, 16);
	}

	private static final class StoppedClock implements DateTimeService {
		private Instant now;

		void stopAt(Instant now) {
			this.now = now;
		}

		@Override
		public LocalDateTime getNow() {
			throw new UnsupportedOperationException("The keys tell time by the epoch");
		}

		@Override
		public long currentTimeMillis() {
			return now.toEpochMilli();
		}
	}
}
