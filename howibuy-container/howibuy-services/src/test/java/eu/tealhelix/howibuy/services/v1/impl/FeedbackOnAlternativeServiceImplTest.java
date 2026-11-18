package eu.tealhelix.howibuy.services.v1.impl;

import static eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension.HEALTH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import eu.tealhelix.catalogue.v1.types.CatalogueId;
import eu.tealhelix.catalogue.v1.types.ProductKey;
import eu.tealhelix.catalogue.v1.types.impl.CatalogueIdImpl;
import eu.tealhelix.catalogue.v1.types.impl.ProductKeyImpl;
import eu.tealhelix.common.dao.EntityAlreadyExistsException;
import eu.tealhelix.common.dao.reactive.ReactivePersistenceContext;
import eu.tealhelix.common.dao.reactive.ReactivePersistenceTxContext;
import eu.tealhelix.common.services.authz.impl.TealHelixAuthorizationImpl;
import eu.tealhelix.common.services.generic.DateTimeService;
import eu.tealhelix.common.test.jpa.MockReactivePersistenceContextFactory;
import eu.tealhelix.common.types.authorization.NotAuthorizedException;
import eu.tealhelix.common.types.validation.BadInputValueException;
import eu.tealhelix.common.types.validation.RequiredInputMissingException;
import eu.tealhelix.common.v1.model.User;
import eu.tealhelix.common.v1.model.impl.UserImpl;
import eu.tealhelix.common.v1.types.impl.UserIdImpl;
import eu.tealhelix.howibuy.dao.FeedbackOnAlternativeDao;
import eu.tealhelix.howibuy.dao.RetailerProductDao;
import eu.tealhelix.howibuy.services.model.Feedback;
import eu.tealhelix.howibuy.services.model.FeedbackKeyContent;
import eu.tealhelix.howibuy.services.model.FeedbackOnAlternative;
import eu.tealhelix.howibuy.services.model.ImmutableAlternativeOffer;
import eu.tealhelix.howibuy.services.model.ImmutableFeedback;
import eu.tealhelix.howibuy.v1.types.FeedbackVote;
import eu.tealhelix.howibuy.v1.types.RetailerProductId;
import eu.tealhelix.howibuy.v1.types.impl.ArchetypeProductIdImpl;
import eu.tealhelix.howibuy.v1.types.impl.RetailerProductIdImpl;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.helpers.test.UniAssertSubscriber;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * A Feedback is recorded with the content of the real Feedback Key it was given with, which {@code FeedbackKeyService}
 * issues and opens; {@code FeedbackKeyServiceTest} covers the keys themselves. That the database refuses a second
 * Feedback of a user with a key is covered by {@code FeedbackOnAlternativeDaoImplTest}.
 */
@ExtendWith(MockitoExtension.class)
class FeedbackOnAlternativeServiceImplTest {
	private static final Duration WAIT = Duration.ofSeconds(300);

	/** A 256-bit secret, base64url; only ever used by this test. */
	private static final String SECRET = "4RHJt6eqoMFRSx8OgQL1CbpliJ75muuNWcJQgTtvCKc";
	private static final long VALIDITY_IN_SECONDS = 86400;

	private static final User USER = new UserImpl(new UserIdImpl("2e788895-0503-4777-a7bd-24e5d61db5b1"), null, null, false, true, Set.of());
	private static final User SERVICE_USER = new UserImpl(new UserIdImpl("2e788895-0503-4777-a7bd-24e5d61db5b1"), null, null, false, false, Set.of());
	private static final CatalogueId CATALOGUE = new CatalogueIdImpl("test-gr");
	private static final CatalogueId OTHER_CATALOGUE = new CatalogueIdImpl("test-cy");
	private static final RetailerProductId YOGHURT = new RetailerProductIdImpl("11111111-1111-1111-1111-111111111111");
	private static final RetailerProductId KEFIR = new RetailerProductIdImpl("44444444-4444-4444-4444-444444444444");
	private static final ProductKey YOGHURT_KEY = new ProductKeyImpl("yoghurt-key");
	private static final ProductKey KEFIR_KEY = new ProductKeyImpl("kefir-key");
	private static final Instant ASSESSED_AT = Instant.parse("2026-11-17T10:15:30Z");
	private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 17, 12, 40, 5);
	private static final String COMMENT = "Tastes the same";

	@Mock
	FeedbackOnAlternativeDao feedbackOnAlternativeDao;

	@Mock
	RetailerProductDao retailerProductDao;

	@Mock
	DateTimeService dateTimeService;

	@Captor
	ArgumentCaptor<FeedbackOnAlternative> storedFeedback;

	@RegisterExtension
	private final MockReactivePersistenceContextFactory persistenceContextFactory = new MockReactivePersistenceContextFactory();

	private FeedbackKeyService feedbackKeyService;

	private FeedbackOnAlternativeServiceImpl sut;

	/**
	 * The key is issued at the time of the assessment and opened an hour later.
	 */
	private String feedbackKey;

	/**
	 * What the key holds, opened as the service opens it.
	 */
	private FeedbackKeyContent keyContent;

	@BeforeEach
	void setUp() {
		lenient().when(dateTimeService.currentTimeMillis()).thenReturn(ASSESSED_AT.plusSeconds(3600).toEpochMilli());
		lenient().when(dateTimeService.getNow()).thenReturn(NOW);
		feedbackKeyService = new FeedbackKeyService(dateTimeService, SECRET, VALIDITY_IN_SECONDS);
		sut = new FeedbackOnAlternativeServiceImpl(new TealHelixAuthorizationImpl(), feedbackKeyService, persistenceContextFactory, feedbackOnAlternativeDao, retailerProductDao,
				dateTimeService);
		feedbackKey = feedbackKeyService.issue(USER.getId(), CATALOGUE, ImmutableAlternativeOffer.builder()
				.scannedProductId(YOGHURT)
				.referenceProductId(new ArchetypeProductIdImpl("22222222-2222-2222-2222-222222222222"))
				.alternativeArchetypeId(new ArchetypeProductIdImpl("33333333-3333-3333-3333-333333333333"))
				.alternativeProductId(KEFIR)
				.compassAttemptId(UUID.fromString("7c1f0e9a-3b2d-4e5f-8a6b-9c0d1e2f3a4b"))
				.assessedAt(ASSESSED_AT)
				.substitutability(4)
				.mostImprovedDimension(HEALTH)
				.referenceOverallScore(0.612374)
				.alternativeOverallScore(0.834119)
				.build());
		keyContent = feedbackKeyService.open(USER.getId(), CATALOGUE, feedbackKey);
	}

	@Test
	void rejectsAServiceUser() {
		assertThrows(NotAuthorizedException.class, () -> sut.recordFeedback(SERVICE_USER, CATALOGUE, feedbackKey, FeedbackVote.USEFUL, null));

		verifyNoInteractions(feedbackOnAlternativeDao, retailerProductDao);
	}

	@Test
	void requiresTheKey() {
		var e = assertThrows(RequiredInputMissingException.class, () -> sut.recordFeedback(USER, CATALOGUE, "", FeedbackVote.USEFUL, null));

		assertEquals("feedbackKey", e.getInputName());
		verifyNoInteractions(feedbackOnAlternativeDao, retailerProductDao);
	}

	@Test
	void requiresTheVote() {
		var e = assertThrows(RequiredInputMissingException.class, () -> sut.recordFeedback(USER, CATALOGUE, feedbackKey, null, null));

		assertEquals("vote", e.getInputName());
		verifyNoInteractions(feedbackOnAlternativeDao, retailerProductDao);
	}

	@Test
	void refusesACommentLongerThanTheLongest() {
		var e = assertThrows(BadInputValueException.class, () -> sut.recordFeedback(USER, CATALOGUE, feedbackKey, FeedbackVote.USEFUL, "x".repeat(1001)));

		assertEquals("comment", e.getInputName());
		verifyNoInteractions(feedbackOnAlternativeDao, retailerProductDao);
	}

	@Test
	void takesACommentAsLongAsTheLongest() {
		givenNoFeedbackYet();
		givenTheProductKeys(Map.of(YOGHURT, YOGHURT_KEY, KEFIR, KEFIR_KEY));

		record(FeedbackVote.USEFUL, "x".repeat(1000));

		assertEquals("x".repeat(1000), storedFeedback.getValue().getFeedback().getComment());
	}

	@Test
	void aBlankCommentIsNone() {
		givenNoFeedbackYet();
		givenTheProductKeys(Map.of(YOGHURT, YOGHURT_KEY, KEFIR, KEFIR_KEY));

		record(FeedbackVote.USEFUL, " \t\n ");

		assertNull(storedFeedback.getValue().getFeedback().getComment());
	}

	@Test
	void refusesAKeyIssuedInAnotherCatalogue() {
		assertThrows(NotAuthorizedException.class, () -> sut.recordFeedback(USER, OTHER_CATALOGUE, feedbackKey, FeedbackVote.USEFUL, null));

		verifyNoInteractions(feedbackOnAlternativeDao, retailerProductDao);
	}

	@Test
	void storesTheFirstFeedbackWithTheContentOfTheKeyAndTheKeysOfItsProducts() {
		givenNoFeedbackYet();
		givenTheProductKeys(Map.of(YOGHURT, YOGHURT_KEY, KEFIR, KEFIR_KEY));

		record(FeedbackVote.USEFUL, COMMENT);

		var stored = storedFeedback.getValue();
		assertEquals(USER.getId(), stored.getUserId());
		assertEquals(CATALOGUE, stored.getCatalogueId());
		assertEquals(keyContent, stored.getKey());
		assertEquals(HEALTH, stored.getKey().offer().getMostImprovedDimension());
		assertEquals(YOGHURT_KEY, stored.getScannedProductKey());
		assertEquals(KEFIR_KEY, stored.getAlternativeProductKey());
		assertEquals(feedback(FeedbackVote.USEFUL, COMMENT), stored.getFeedback());
		assertEquals(NOW, stored.getRecordedAt());
	}

	/**
	 * The Catalogue Sync deletes the products the Retailer's feed removes, and with them their keys.
	 */
	@Test
	void aProductThatLeftHowiBuyLeavesItsKeyUnknown() {
		givenNoFeedbackYet();
		givenTheProductKeys(Map.of(YOGHURT, YOGHURT_KEY));

		record(FeedbackVote.NOT_USEFUL, null);

		assertEquals(YOGHURT_KEY, storedFeedback.getValue().getScannedProductKey());
		assertNull(storedFeedback.getValue().getAlternativeProductKey());
	}

	@Test
	void theSameVoteAndCommentAgainChangeNothing() {
		givenTheFeedback(feedback(FeedbackVote.USEFUL, COMMENT));

		sut.recordFeedback(USER, CATALOGUE, feedbackKey, FeedbackVote.USEFUL, COMMENT).await().atMost(WAIT);

		verify(feedbackOnAlternativeDao, never()).store(any(), any());
		verify(feedbackOnAlternativeDao, never()).changeFeedback(any(), any(), any(), any(), any());
	}

	@Test
	void anotherVoteReplacesTheFeedback() {
		assertReplaces(feedback(FeedbackVote.USEFUL, COMMENT), feedback(FeedbackVote.NOT_USEFUL, COMMENT));
	}

	@Test
	void anotherCommentReplacesTheFeedback() {
		assertReplaces(feedback(FeedbackVote.USEFUL, COMMENT), feedback(FeedbackVote.USEFUL, "Too sour"));
	}

	@Test
	void noCommentRemovesTheOneStored() {
		assertReplaces(feedback(FeedbackVote.USEFUL, COMMENT), feedback(FeedbackVote.USEFUL, null));
	}

	/**
	 * A double click sends two first requests with the key; both may find no Feedback and store one, and the database
	 * takes only the first.
	 */
	@Test
	void aRequestThatLosesTheRaceToStoreTheFeedbackIsAppliedToTheWinnersFeedback() {
		when(feedbackOnAlternativeDao.findFeedback(any(ReactivePersistenceContext.class), eq(USER), eq(keyContent)))
				.thenReturn(Uni.createFrom().item(Optional.empty()))
				.thenReturn(Uni.createFrom().item(Optional.of(feedback(FeedbackVote.USEFUL, null))));
		givenTheProductKeys(Map.of(YOGHURT, YOGHURT_KEY, KEFIR, KEFIR_KEY));
		when(feedbackOnAlternativeDao.store(any(ReactivePersistenceTxContext.class), any())).thenReturn(Uni.createFrom().failure(new EntityAlreadyExistsException("taken", null)));
		when(feedbackOnAlternativeDao.changeFeedback(any(ReactivePersistenceTxContext.class), eq(USER), eq(keyContent), eq(feedback(FeedbackVote.NOT_USEFUL, COMMENT)), eq(NOW)))
				.thenReturn(Uni.createFrom().voidItem());

		sut.recordFeedback(USER, CATALOGUE, feedbackKey, FeedbackVote.NOT_USEFUL, COMMENT).await().atMost(WAIT);

		verify(feedbackOnAlternativeDao).changeFeedback(any(ReactivePersistenceTxContext.class), eq(USER), eq(keyContent), eq(feedback(FeedbackVote.NOT_USEFUL, COMMENT)), eq(NOW));
	}

	/**
	 * The database refuses a second Feedback only once the first is committed, so a refused Feedback can always be read
	 * back; one that cannot means something deleted it in between, which nothing in the application does.
	 */
	@Test
	void aFeedbackThatVanishesAfterItsStoringWasRefusedIsAnIllegalState() {
		givenNoFeedbackYet();
		givenTheProductKeys(Map.of(YOGHURT, YOGHURT_KEY, KEFIR, KEFIR_KEY));
		when(feedbackOnAlternativeDao.store(any(ReactivePersistenceTxContext.class), any())).thenReturn(Uni.createFrom().failure(new EntityAlreadyExistsException("taken", null)));

		var failure = UniAssertSubscriber.create();
		sut.recordFeedback(USER, CATALOGUE, feedbackKey, FeedbackVote.USEFUL, null).subscribe().withSubscriber(failure);

		failure.awaitFailure(WAIT).assertFailedWith(IllegalStateException.class, USER.getId().asString());
	}

	private void assertReplaces(Feedback stored, Feedback requested) {
		givenTheFeedback(stored);
		when(feedbackOnAlternativeDao.changeFeedback(any(ReactivePersistenceTxContext.class), eq(USER), eq(keyContent), eq(requested), eq(NOW)))
				.thenReturn(Uni.createFrom().voidItem());

		sut.recordFeedback(USER, CATALOGUE, feedbackKey, requested.getVote(), requested.getComment()).await().atMost(WAIT);

		verify(feedbackOnAlternativeDao).changeFeedback(any(ReactivePersistenceTxContext.class), eq(USER), eq(keyContent), eq(requested), eq(NOW));
		verify(feedbackOnAlternativeDao, never()).store(any(), any());
	}

	/**
	 * Record a first Feedback, which the captor holds.
	 */
	private void record(FeedbackVote vote, String comment) {
		when(feedbackOnAlternativeDao.store(any(ReactivePersistenceTxContext.class), storedFeedback.capture())).thenReturn(Uni.createFrom().voidItem());

		sut.recordFeedback(USER, CATALOGUE, feedbackKey, vote, comment).await().atMost(WAIT);
	}

	private void givenNoFeedbackYet() {
		when(feedbackOnAlternativeDao.findFeedback(any(ReactivePersistenceContext.class), eq(USER), eq(keyContent))).thenReturn(Uni.createFrom().item(Optional.empty()));
	}

	private void givenTheFeedback(Feedback feedback) {
		when(feedbackOnAlternativeDao.findFeedback(any(ReactivePersistenceContext.class), eq(USER), eq(keyContent))).thenReturn(Uni.createFrom().item(Optional.of(feedback)));
	}

	private void givenTheProductKeys(Map<RetailerProductId, ProductKey> productKeys) {
		when(retailerProductDao.findProductKeys(any(ReactivePersistenceContext.class), eq(Set.of(YOGHURT, KEFIR)))).thenReturn(Uni.createFrom().item(productKeys));
	}

	private static Feedback feedback(FeedbackVote vote, String comment) {
		return ImmutableFeedback.builder().vote(vote).comment(comment).build();
	}
}
