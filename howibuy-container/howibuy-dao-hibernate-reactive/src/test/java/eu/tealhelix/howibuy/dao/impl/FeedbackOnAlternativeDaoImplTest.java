package eu.tealhelix.howibuy.dao.impl;

import static eu.tealhelix.common.test.testcontainers.DockerImageNames.POSTGRES_IMAGE;
import static eu.tealhelix.howibuy.dao.impl.TestEntities.catalogue;
import static eu.tealhelix.howibuy.dao.impl.TestEntities.retailer;
import static eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension.ANIMAL_WELFARE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import eu.tealhelix.catalogue.v1.types.impl.CatalogueIdImpl;
import eu.tealhelix.catalogue.v1.types.impl.ProductKeyImpl;
import eu.tealhelix.common.dao.EntityAlreadyExistsException;
import eu.tealhelix.common.dao.reactive.ReactivePersistenceContextFactory;
import eu.tealhelix.common.dao.reactive.hibernate.ReactivePersistenceContextFactoryImpl;
import eu.tealhelix.common.test.jpa.HibernateReactiveExtension;
import eu.tealhelix.common.test.liquibase.LiquibaseExtension;
import eu.tealhelix.common.types.entity.NotFoundException;
import eu.tealhelix.common.v1.types.UserId;
import eu.tealhelix.common.v1.types.impl.UserIdImpl;
import eu.tealhelix.howibuy.dao.jpa.UserProfileEntity;
import eu.tealhelix.howibuy.services.model.AlternativeOffer;
import eu.tealhelix.howibuy.services.model.Feedback;
import eu.tealhelix.howibuy.services.model.FeedbackKeyContent;
import eu.tealhelix.howibuy.services.model.FeedbackOnAlternative;
import eu.tealhelix.howibuy.services.model.ImmutableAlternativeOffer;
import eu.tealhelix.howibuy.services.model.ImmutableFeedback;
import eu.tealhelix.howibuy.services.model.ImmutableFeedbackOnAlternative;
import eu.tealhelix.howibuy.v1.types.FeedbackVote;
import eu.tealhelix.howibuy.v1.types.impl.ArchetypeProductIdImpl;
import eu.tealhelix.howibuy.v1.types.impl.RetailerProductIdImpl;
import io.smallrye.mutiny.helpers.test.UniAssertSubscriber;
import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A user's first Feedback with a Feedback Key is stored with the offer of the key, found again by the user, the key's id
 * and the key's two products, and changed in place.
 * <p>
 * The stored rows are read back with JDBC: the test is about the mapping of the rows, which reading them through the
 * same mapping could not check.
 */
@Testcontainers
public class FeedbackOnAlternativeDaoImplTest {
	private static final long ASYNC_WAIT_SECONDS = 300;

	private static final UUID RETAILER = UUID.fromString("8e2b5d17-4c90-4a3f-b6e1-29d7f0c3a854");
	private static final String CATALOGUE = "test-gr";
	private static final UUID USER = UUID.fromString("b51f7c3e-0a28-4d96-8e4b-6c13f9a2d750");
	private static final UUID OTHER_USER = UUID.fromString("2c9e4a71-5b3d-4f08-a6c2-d8e17b4f0936");
	private static final UUID YOGHURT = UUID.fromString("f4a81c26-3d7e-4b59-9e02-5c6b7d8a1e43");
	private static final UUID FETA = UUID.fromString("f4a81c26-3d7e-4b59-9e02-5c6b7d8a1e44");
	private static final UUID KEFIR = UUID.fromString("f4a81c26-3d7e-4b59-9e02-5c6b7d8a1e45");
	private static final UUID AYRAN = UUID.fromString("f4a81c26-3d7e-4b59-9e02-5c6b7d8a1e46");
	private static final UUID YOGHURT_ARCHETYPE = UUID.fromString("6a3d9e15-c2b7-4f80-8d14-e7f05a2b9c31");
	private static final UUID KEFIR_ARCHETYPE = UUID.fromString("6a3d9e15-c2b7-4f80-8d14-e7f05a2b9c32");
	private static final UUID ATTEMPT = UUID.fromString("93c0e7b2-1f45-4d8a-b6e9-0a72c5d4f186");
	private static final Instant ASSESSED_AT = Instant.parse("2026-11-17T08:30:15Z");
	private static final LocalDateTime RECORDED_AT = LocalDateTime.of(2026, 11, 17, 10, 45, 30);
	private static final LocalDateTime CHANGED_AT = LocalDateTime.of(2026, 11, 17, 11, 5, 0);
	private static final int KEY_ID = -1_234_567_890;

	@Container
	private static final PostgreSQLContainer postgres = new PostgreSQLContainer(POSTGRES_IMAGE);

	private static final TestDatabase database = new TestDatabase(postgres);

	@RegisterExtension
	@SuppressWarnings("unused")
	private static final LiquibaseExtension liquibaseExtension =
			new LiquibaseExtension(postgres::getJdbcUrl, postgres.getUsername(), postgres.getPassword(), "howibuy.db.changelog.xml", "test");

	@RegisterExtension
	@SuppressWarnings("unused")
	private static final HibernateReactiveExtension hibernateReactiveExtension =
			new HibernateReactiveExtension(postgres::getJdbcUrl, postgres.getUsername(), postgres.getPassword());

	@BeforeAll
	static void setUp(Mutiny.SessionFactory sessionFactory) {
		var user = new UserProfileEntity();
		user.setId(USER);
		var otherUser = new UserProfileEntity();
		otherUser.setId(OTHER_USER);
		sessionFactory.withTransaction(session -> session.persistAll(retailer(RETAILER, "Test Retailer"), catalogue(CATALOGUE, RETAILER, "GR", "el"), user, otherUser))
				.await().atMost(Duration.ofSeconds(ASYNC_WAIT_SECONDS));
	}

	@BeforeEach
	void deleteFeedback() throws SQLException {
		database.execute("DELETE FROM TH_FEEDBACK_ON_ALTERNATIVE");
	}

	@Test
	void storesTheFeedbackWithTheOfferItWasGivenOn(Mutiny.SessionFactory sessionFactory) throws SQLException {
		var sut = new FeedbackOnAlternativeDaoImpl();

		store(new ReactivePersistenceContextFactoryImpl(sessionFactory), sut, feedback(USER, key(KEY_ID, YOGHURT, KEFIR), FeedbackVote.USEFUL, "Tastes the same"));

		var stored = database.rows("SELECT id, user_profile_id, catalogue_id, feedback_key_id, scanned_retailer_product_id, scanned_product_key, reference_archetype_product_id, "
				+ "alternative_retailer_product_id, alternative_product_key, alternative_archetype_product_id, substitutability, most_improved_dimension, "
				+ "reference_overall_score, alternative_overall_score, compass_attempt_id, assessed_at, recorded_at, changed_at, vote, comment FROM TH_FEEDBACK_ON_ALTERNATIVE");
		assertEquals(1, stored.size());
		var row = stored.getFirst();
		assertEquals(USER, row.get("user_profile_id"));
		assertEquals(CATALOGUE, row.get("catalogue_id"));
		assertEquals(KEY_ID, row.get("feedback_key_id"));
		assertEquals(YOGHURT, row.get("scanned_retailer_product_id"));
		assertEquals("yoghurt-key", row.get("scanned_product_key"));
		assertEquals(YOGHURT_ARCHETYPE, row.get("reference_archetype_product_id"));
		assertEquals(KEFIR, row.get("alternative_retailer_product_id"));
		assertEquals("kefir-key", row.get("alternative_product_key"));
		assertEquals(KEFIR_ARCHETYPE, row.get("alternative_archetype_product_id"));
		assertEquals(4, ((Number) row.get("substitutability")).intValue());
		assertEquals("ANIMAL_WELFARE", row.get("most_improved_dimension"));
		assertEquals(0.25, row.get("reference_overall_score"));
		assertEquals(0.75, row.get("alternative_overall_score"));
		assertEquals(ATTEMPT, row.get("compass_attempt_id"));
		assertEquals(LocalDateTime.ofInstant(ASSESSED_AT, ZoneId.systemDefault()), row.get("assessed_at"), "in the server's time zone, as every time");
		assertEquals(RECORDED_AT, row.get("recorded_at"));
		assertNull(row.get("changed_at"));
		assertEquals("USEFUL", row.get("vote"));
		assertEquals("Tastes the same", row.get("comment"));
	}

	@Test
	void storesAFeedbackWithoutAnAttemptACommentOrProductKeys(Mutiny.SessionFactory sessionFactory) throws SQLException {
		var sut = new FeedbackOnAlternativeDaoImpl();
		var key = new FeedbackKeyContent(KEY_ID, ImmutableAlternativeOffer.copyOf(offer(YOGHURT, KEFIR)).withCompassAttemptId(null));
		var feedback = ImmutableFeedbackOnAlternative.copyOf(feedback(USER, key, FeedbackVote.NOT_USEFUL, null))
				.withScannedProductKey(null)
				.withAlternativeProductKey(null);

		store(new ReactivePersistenceContextFactoryImpl(sessionFactory), sut, feedback);

		var stored = database.rows("SELECT scanned_product_key, alternative_product_key, compass_attempt_id, vote, comment FROM TH_FEEDBACK_ON_ALTERNATIVE");
		assertEquals(1, stored.size());
		var row = stored.getFirst();
		assertNull(row.get("scanned_product_key"));
		assertNull(row.get("alternative_product_key"));
		assertNull(row.get("compass_attempt_id"));
		assertEquals("NOT_USEFUL", row.get("vote"));
		assertNull(row.get("comment"));
	}

	@Test
	void findsTheFeedbackOfTheUserWithTheKey(Mutiny.SessionFactory sessionFactory) {
		var sut = new FeedbackOnAlternativeDaoImpl();
		var factory = new ReactivePersistenceContextFactoryImpl(sessionFactory);
		var key = key(KEY_ID, YOGHURT, KEFIR);
		store(factory, sut, feedback(USER, key, FeedbackVote.USEFUL, "Tastes the same"));

		var found = factory.withoutTransaction(em -> sut.findFeedback(em, userId(USER), key)).await().atMost(Duration.ofSeconds(ASYNC_WAIT_SECONDS));

		assertEquals(Optional.of(vote(FeedbackVote.USEFUL, "Tastes the same")), found);
	}

	@Test
	void findsNothingWithAKeyTheUserHasNotVotedWith(Mutiny.SessionFactory sessionFactory) {
		var sut = new FeedbackOnAlternativeDaoImpl();

		var found = new ReactivePersistenceContextFactoryImpl(sessionFactory).withoutTransaction(em -> sut.findFeedback(em, userId(USER), key(KEY_ID, YOGHURT, KEFIR)))
				.await().atMost(Duration.ofSeconds(ASYNC_WAIT_SECONDS));

		assertEquals(Optional.empty(), found);
	}

	/**
	 * The second key differs from the first in everything but its id and its two products, which is the same Feedback
	 * Key as far as the user's Feedback goes.
	 */
	@Test
	void refusesASecondFeedbackOfTheUserWithTheSameKeyIdAndProducts(Mutiny.SessionFactory sessionFactory) throws SQLException {
		var sut = new FeedbackOnAlternativeDaoImpl();
		var factory = new ReactivePersistenceContextFactoryImpl(sessionFactory);
		store(factory, sut, feedback(USER, key(KEY_ID, YOGHURT, KEFIR), FeedbackVote.USEFUL, null));
		var sameKey = new FeedbackKeyContent(KEY_ID, ImmutableAlternativeOffer.copyOf(offer(YOGHURT, KEFIR))
				.withAssessedAt(ASSESSED_AT.plusSeconds(3600))
				.withCompassAttemptId(null)
				.withAlternativeArchetypeId(new ArchetypeProductIdImpl(YOGHURT_ARCHETYPE.toString())));

		var subscriber = UniAssertSubscriber.create();
		factory.withTransaction(tx -> sut.store(tx, feedback(USER, sameKey, FeedbackVote.NOT_USEFUL, null))).subscribe().withSubscriber(subscriber);

		subscriber.awaitFailure(Duration.ofSeconds(ASYNC_WAIT_SECONDS)).assertFailedWith(EntityAlreadyExistsException.class);
		assertEquals(List.of("USEFUL"), database.rows("SELECT vote FROM TH_FEEDBACK_ON_ALTERNATIVE").stream().map(row -> row.get("vote")).toList());
	}

	@Test
	void theSameKeyIdWithAnotherUserOrAnotherPairOfProductsIsAFeedbackOfItsOwn(Mutiny.SessionFactory sessionFactory) throws SQLException {
		var sut = new FeedbackOnAlternativeDaoImpl();
		var factory = new ReactivePersistenceContextFactoryImpl(sessionFactory);
		store(factory, sut,
				feedback(USER, key(KEY_ID, YOGHURT, KEFIR), FeedbackVote.USEFUL, "first"),
				feedback(OTHER_USER, key(KEY_ID, YOGHURT, KEFIR), FeedbackVote.USEFUL, "other user"),
				feedback(USER, key(KEY_ID, FETA, KEFIR), FeedbackVote.USEFUL, "other scanned product"),
				feedback(USER, key(KEY_ID, YOGHURT, AYRAN), FeedbackVote.USEFUL, "other Alternative"));

		assertEquals(4, database.rows("SELECT id FROM TH_FEEDBACK_ON_ALTERNATIVE").size());
		assertEquals("first", findComment(factory, sut, USER, key(KEY_ID, YOGHURT, KEFIR)));
		assertEquals("other user", findComment(factory, sut, OTHER_USER, key(KEY_ID, YOGHURT, KEFIR)));
		assertEquals("other scanned product", findComment(factory, sut, USER, key(KEY_ID, FETA, KEFIR)));
		assertEquals("other Alternative", findComment(factory, sut, USER, key(KEY_ID, YOGHURT, AYRAN)));
	}

	@Test
	void changesTheVoteAndTheCommentOfTheFeedbackOnly(Mutiny.SessionFactory sessionFactory) throws SQLException {
		var sut = new FeedbackOnAlternativeDaoImpl();
		var factory = new ReactivePersistenceContextFactoryImpl(sessionFactory);
		var key = key(KEY_ID, YOGHURT, KEFIR);
		store(factory, sut,
				feedback(USER, key, FeedbackVote.USEFUL, "Tastes the same"),
				feedback(OTHER_USER, key, FeedbackVote.USEFUL, "Tastes the same"));

		factory.withTransaction(tx -> sut.changeFeedback(tx, userId(USER), key, vote(FeedbackVote.NOT_USEFUL, null), CHANGED_AT))
				.await().atMost(Duration.ofSeconds(ASYNC_WAIT_SECONDS));

		var changed = database.rows("SELECT vote, comment, recorded_at, changed_at FROM TH_FEEDBACK_ON_ALTERNATIVE WHERE user_profile_id = '" + USER + "'").getFirst();
		assertEquals("NOT_USEFUL", changed.get("vote"));
		assertNull(changed.get("comment"), "the comment removed along with the vote changed");
		assertEquals(RECORDED_AT, changed.get("recorded_at"), "the time of the first vote kept");
		assertEquals(CHANGED_AT, changed.get("changed_at"));
		var untouched = database.rows("SELECT vote, comment, changed_at FROM TH_FEEDBACK_ON_ALTERNATIVE WHERE user_profile_id = '" + OTHER_USER + "'").getFirst();
		assertEquals("USEFUL", untouched.get("vote"));
		assertEquals("Tastes the same", untouched.get("comment"));
		assertNull(untouched.get("changed_at"));
	}

	@Test
	void changingAFeedbackTheUserHasNotGivenFails(Mutiny.SessionFactory sessionFactory) {
		var sut = new FeedbackOnAlternativeDaoImpl();

		var subscriber = UniAssertSubscriber.create();
		new ReactivePersistenceContextFactoryImpl(sessionFactory)
				.withTransaction(tx -> sut.changeFeedback(tx, userId(USER), key(KEY_ID, YOGHURT, KEFIR), vote(FeedbackVote.NOT_USEFUL, null), CHANGED_AT))
				.subscribe().withSubscriber(subscriber);

		subscriber.awaitFailure(Duration.ofSeconds(ASYNC_WAIT_SECONDS)).assertFailedWith(NotFoundException.class);
	}

	private static void store(ReactivePersistenceContextFactory factory, FeedbackOnAlternativeDaoImpl sut, FeedbackOnAlternative... feedbacks) {
		for (var feedback : feedbacks) {
			factory.withTransaction(tx -> sut.store(tx, feedback)).await().atMost(Duration.ofSeconds(ASYNC_WAIT_SECONDS));
		}
	}

	private static String findComment(ReactivePersistenceContextFactory factory, FeedbackOnAlternativeDaoImpl sut, UUID user, FeedbackKeyContent key) {
		return factory.withoutTransaction(em -> sut.findFeedback(em, userId(user), key)).await().atMost(Duration.ofSeconds(ASYNC_WAIT_SECONDS))
				.orElseThrow()
				.getComment();
	}

	private static UserId userId(UUID user) {
		return new UserIdImpl(user.toString());
	}

	private static FeedbackOnAlternative feedback(UUID user, FeedbackKeyContent key, FeedbackVote vote, String comment) {
		return ImmutableFeedbackOnAlternative.builder()
				.userId(userId(user))
				.catalogueId(new CatalogueIdImpl(CATALOGUE))
				.key(key)
				.scannedProductKey(new ProductKeyImpl("yoghurt-key"))
				.alternativeProductKey(new ProductKeyImpl("kefir-key"))
				.feedback(vote(vote, comment))
				.recordedAt(RECORDED_AT)
				.build();
	}

	private static Feedback vote(FeedbackVote vote, String comment) {
		return ImmutableFeedback.builder().vote(vote).comment(comment).build();
	}

	private static FeedbackKeyContent key(int id, UUID scannedProduct, UUID alternativeProduct) {
		return new FeedbackKeyContent(id, offer(scannedProduct, alternativeProduct));
	}

	private static AlternativeOffer offer(UUID scannedProduct, UUID alternativeProduct) {
		return ImmutableAlternativeOffer.builder()
				.scannedProductId(new RetailerProductIdImpl(scannedProduct.toString()))
				.referenceProductId(new ArchetypeProductIdImpl(YOGHURT_ARCHETYPE.toString()))
				.alternativeArchetypeId(new ArchetypeProductIdImpl(KEFIR_ARCHETYPE.toString()))
				.alternativeProductId(new RetailerProductIdImpl(alternativeProduct.toString()))
				.compassAttemptId(ATTEMPT)
				.assessedAt(ASSESSED_AT)
				.substitutability(4)
				.mostImprovedDimension(ANIMAL_WELFARE)
				.referenceOverallScore(0.25)
				.alternativeOverallScore(0.75)
				.build();
	}
}
