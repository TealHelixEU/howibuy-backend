package eu.tealhelix.howibuy.tests;

import static eu.tealhelix.howibuy.tests.AssessmentFixtures.BASE;
import static eu.tealhelix.howibuy.tests.AssessmentFixtures.CATALOGUE_CY;
import static eu.tealhelix.howibuy.tests.AssessmentFixtures.CATALOGUE_GR;
import static eu.tealhelix.howibuy.tests.AssessmentFixtures.as;
import static eu.tealhelix.howibuy.tests.AssessmentFixtures.listing;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import jakarta.inject.Inject;

import eu.tealhelix.catalogue.v1.types.impl.CatalogueIdImpl;
import eu.tealhelix.common.test.quarkus.PostgresTestResource;
import eu.tealhelix.common.v1.model.User;
import eu.tealhelix.common.v1.model.impl.UserImpl;
import eu.tealhelix.common.v1.types.impl.UserIdImpl;
import eu.tealhelix.howibuy.jaxrs.authentication.jwt.Authentication;
import eu.tealhelix.howibuy.jaxrs.authentication.jwt.TokenHelper;
import eu.tealhelix.howibuy.scoring.v1.ScientificWeights;
import eu.tealhelix.howibuy.services.v1.ai.ProductAssessmentAiFacade;
import eu.tealhelix.howibuy.services.v1.impl.ArchetypeCorpus;
import eu.tealhelix.howibuy.services.v1.impl.FeedbackKeyService;
import eu.tealhelix.howibuy.services.v1.impl.ScoredArchetypes;
import eu.tealhelix.howibuy.services.v1.labels.Labels;
import eu.tealhelix.howibuy.v1.types.ArchetypeProductId;
import eu.tealhelix.howibuy.v1.types.RecommendationType;
import eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension;
import eu.tealhelix.howibuy.v1.types.impl.ArchetypeProductIdImpl;
import io.quarkus.test.common.ResourceArg;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Assessing the products a user scans in a Catalogue against a real database, and voting on the Alternatives with their
 * Feedback Keys, with the products brought in through the Catalogue Changes as the Catalogue Sync brings them, and
 * classified through Classification Attempts. JWT decoding is
 * faked (a stubbed {@link TokenHelper}), and the language model is replaced by one that fails the request if the
 * assessment asks it anything.
 */
@QuarkusTest
@WithTestResource(value = PostgresTestResource.class, initArgs = @ResourceArg(name = "contexts", value = "appdata"))
public class ProductAssessmentTest {
	/**
	 * The JSON numbers are read back as floats.
	 */
	private static final double SCORE_TOLERANCE = 1e-6;
	/**
	 * A Feedback Key holds a score to 1/65535.
	 */
	private static final double KEY_SCORE_TOLERANCE = 1e-5;

	private static final User SHOPPER = new UserImpl(new UserIdImpl("8b5e2a17-4c9d-4f3e-a1b6-7d0c3e9f2a55"), "shopper", null, false, true, Set.of());
	private static final User OTHER_SHOPPER = new UserImpl(new UserIdImpl("8b5e2a17-4c9d-4f3e-a1b6-7d0c3e9f2a56"), "other-shopper", null, false, true, Set.of());

	/**
	 * The shoppers scan in the Greek Catalogue with a token of the token exchange, and without a Catalogue with any other
	 * token, such as the handoff token.
	 */
	private static final Map<String, Authentication> AUTHENTICATIONS_BY_TOKEN = AssessmentFixtures.authenticationsWith(Map.of(
			"shopper", new Authentication(SHOPPER, new CatalogueIdImpl(CATALOGUE_GR)),
			"other-shopper", new Authentication(OTHER_SHOPPER, new CatalogueIdImpl(CATALOGUE_GR)),
			"shopper-without-catalogue", new Authentication(SHOPPER, null)));

	@Inject
	DataSource dataSource;

	@Inject
	ArchetypeCorpus archetypeCorpus;

	@Inject
	FeedbackKeyService feedbackKeyService;

	/**
	 * An archetype of the seed data.
	 */
	private String archetype;

	private AssessmentFixtures fixtures;

	@BeforeEach
	void setUp() throws SQLException {
		QuarkusMock.installMockForType(new StubTokenHelper(AUTHENTICATIONS_BY_TOKEN), TokenHelper.class);
		QuarkusMock.installMockForType(new UnreachableProductAssessmentAiFacade(), ProductAssessmentAiFacade.class);
		fixtures = new AssessmentFixtures(dataSource);
		fixtures.reset();
		archetype = fixtures.rows("SELECT id::text FROM TH_ARCHETYPE_PRODUCT ORDER BY id LIMIT 1").getFirst();
		try (var c = dataSource.getConnection(); var s = c.createStatement()) {
			s.execute("DELETE FROM TH_FEEDBACK_ON_ALTERNATIVE");
			for (var shopper : List.of(SHOPPER, OTHER_SHOPPER)) {
				s.execute("INSERT INTO TH_USER_PROFILE (id) VALUES ('" + shopper.getId().asString() + "') ON CONFLICT (id) DO NOTHING");
			}
		}
	}

	@Test
	void aClassifiedProductIsAssessedWithItsArchetypeAndHowItWasIdentified() throws SQLException {
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.classify("yoghurt", "h1", archetype);

		assessSingle("shopper", single("yoghurt", "el"), 200)
				.contentType(JSON)
				.body("productKey", equalTo("yoghurt"))
				.body("type", equalTo("SUCCESS"))
				.body("failureReason", equalTo(null))
				.body("recommendation", notNullValue())
				.body("diagnostics", equalTo(classified("yoghurt", false)));
	}

	@Test
	void aProductOfTheRetailerThatIsNotKnownIsUnknown() {
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));

		assessSingle("shopper", single("soap", "el"), 200)
				.body("productKey", equalTo("soap"))
				.body("type", equalTo("FAILURE_TO_IDENTIFY"))
				.body("failureReason", equalTo("UNKNOWN_PRODUCT"))
				.body("diagnostics", equalTo(null))
				.body("recommendation", equalTo(null))
				.body("alternatives", equalTo(List.of()));
	}

	@Test
	void aProductThatWasNeverClassifiedIsNotClassified() {
		fixtures.applyProduct("honey", 1, "h1", listing(CATALOGUE_GR, true));

		assessSingle("shopper", single("honey", "el"), 200)
				.body("type", equalTo("FAILURE_TO_IDENTIFY"))
				.body("failureReason", equalTo("NOT_CLASSIFIED"))
				.body("diagnostics", equalTo(notClassified("honey")));
	}

	@Test
	void aProductThatNoArchetypeMatchesHasNoMatchingArchetype() {
		fixtures.applyProduct("soap", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.classify("soap", "h1", null);

		assessSingle("shopper", single("soap", "el"), 200)
				.body("type", equalTo("FAILURE_TO_IDENTIFY"))
				.body("failureReason", equalTo("NO_MATCHING_ARCHETYPE"))
				.body("diagnostics", equalTo(noMatchingArchetype("soap")));
	}

	@Test
	void aProductIsAssessedWhetherItsListingIsInactiveOrItIsListedOnlyInAnotherCatalogue() throws SQLException {
		fixtures.applyProduct("feta", 1, "h1", listing(CATALOGUE_GR, false));
		fixtures.applyProduct("halloumi", 2, "h2", listing(CATALOGUE_CY, true));
		fixtures.classify("feta", "h1", archetype);
		fixtures.classify("halloumi", "h2", archetype);

		assessSingle("shopper", single("feta", "el"), 200)
				.body("type", equalTo("SUCCESS"))
				.body("diagnostics", equalTo(classified("feta", false)));
		assessSingle("shopper", single("halloumi", "el"), 200)
				.body("type", equalTo("SUCCESS"))
				.body("diagnostics", equalTo(classified("halloumi", false)));
	}

	/**
	 * A product that changed since it was classified waits for its Classification to be resolved again, and is assessed
	 * with the archetype it has meanwhile.
	 */
	@Test
	void aProductThatChangedSinceItWasClassifiedIsAssessedWithItsArchetypeAndPending() throws SQLException {
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.classify("yoghurt", "h1", archetype);
		fixtures.applyProduct("yoghurt", 2, "h2", listing(CATALOGUE_GR, true));

		assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("type", equalTo("SUCCESS"))
				.body("diagnostics", equalTo(classified("yoghurt", true)));
	}

	@Test
	void aProductScoringAtLeastTheGateIsGoodEnough() throws SQLException {
		var reference = anArchetypeRecommendedAs(RecommendationType.GOOD_ENOUGH);
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.classify("yoghurt", "h1", reference.asString());

		var outcome = assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("type", equalTo("SUCCESS"))
				.body("recommendation", equalTo("GOOD_ENOUGH"))
				.body("alternatives", equalTo(List.of()))
				.extract().jsonPath();

		assertEquals(scientificOverallScoreOf(reference), outcome.getDouble("referenceOverallScore"), SCORE_TOLERANCE);
	}

	@Test
	void aProductWithoutANutriScoreHasNoScore() throws SQLException {
		var reference = anArchetypeRecommendedAs(RecommendationType.NO_SCORE);
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.classify("yoghurt", "h1", reference.asString());

		assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("type", equalTo("SUCCESS"))
				.body("recommendation", equalTo("NO_SCORE"))
				.body("referenceOverallScore", equalTo(null))
				.body("alternatives", equalTo(List.of()));
	}

	/**
	 * Nothing better in the Catalogue, the scanned product has no Alternative, whether its own Listing is active or not.
	 */
	@Test
	void aProductHasNoAlternativeWhenTheCatalogueStocksNothingBetterEvenWithItsListingInactive() throws SQLException {
		var archetypes = anArchetypeAndOneOfItsPool();
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, false));
		fixtures.classify("yoghurt", "h1", archetypes.reference().asString());

		var outcome = assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("type", equalTo("SUCCESS"))
				.body("recommendation", equalTo("NO_ALTERNATIVE"))
				.body("alternatives", equalTo(List.of()))
				.extract().jsonPath();

		assertEquals(scientificOverallScoreOf(archetypes.reference()), outcome.getDouble("referenceOverallScore"), SCORE_TOLERANCE);
	}

	/**
	 * The price is written as a plain number without its trailing zeros: 2, rather than 2.0000 or 2E+0.
	 */
	@Test
	void anAlternativeNamesTheCheapestProductOfItsArchetypeActivelyListedInTheCatalogue() throws SQLException {
		var archetypes = anArchetypeAndOneOfItsPool();
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.applyProduct("kefir", 2, "h2", listing(CATALOGUE_GR, true, "2.0000"));
		fixtures.applyProduct("kefir-organic", 3, "h3", listing(CATALOGUE_GR, true, "3.4900"));
		fixtures.applyProduct("kefir-on-offer", 4, "h4", listing(CATALOGUE_GR, false, "0.9900"));
		fixtures.applyProduct("kefir-in-cyprus", 5, "h5", listing(CATALOGUE_CY, true, "0.8900"));
		fixtures.classify("yoghurt", "h1", archetypes.reference().asString());
		for (var product : Map.of("kefir", "h2", "kefir-organic", "h3", "kefir-on-offer", "h4", "kefir-in-cyprus", "h5").entrySet()) {
			fixtures.classify(product.getKey(), product.getValue(), archetypes.better().asString());
		}

		var response = assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("recommendation", equalTo("RECOMMENDED"))
				.body("alternatives.size()", equalTo(1))
				.body("alternatives[0].archetype.id", equalTo(archetypes.better().asString()))
				.body("alternatives[0].substitutability", equalTo(archetypes.substitutability()))
				.body("alternatives[0].product.productKey", equalTo("kefir"))
				.body("alternatives[0].product.name", equalTo("kefir"))
				.body("alternatives[0].product.language", equalTo("el"))
				.body("alternatives[0].product.currency", equalTo("EUR"))
				.extract();

		var body = response.asString();
		assertTrue(Pattern.compile("\"price\":2[,}]").matcher(body).find(), "the price as a plain number: " + body);
		var outcome = response.jsonPath();
		assertEquals(scientificOverallScoreOf(archetypes.reference()), outcome.getDouble("referenceOverallScore"), SCORE_TOLERANCE);
		assertEquals(scientificOverallScoreOf(archetypes.better()), outcome.getDouble("alternatives[0].overallScore"), SCORE_TOLERANCE);
	}

	/**
	 * The key opens, for the shopper and the Catalogue of the token, to the products and archetypes of the offer.
	 */
	@Test
	void anAlternativeCarriesAFeedbackKeyThatNamesItsOffer() throws SQLException {
		var archetypes = givenTheYoghurtAndTheKefirThatMayStandInForIt();

		var outcome = assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("alternatives.size()", equalTo(1))
				.extract().jsonPath();

		var offer = feedbackKeyService.open(SHOPPER.getId(), new CatalogueIdImpl(CATALOGUE_GR), outcome.getString("alternatives[0].feedbackKey")).offer();
		assertEquals(fixtures.productId("yoghurt"), offer.getScannedProductId().asString());
		assertEquals(archetypes.reference(), offer.getReferenceProductId());
		assertEquals(archetypes.better(), offer.getAlternativeArchetypeId());
		assertEquals(fixtures.productId("kefir"), offer.getAlternativeProductId().asString());
		assertEquals(archetypes.substitutability(), offer.getSubstitutability());
		assertEquals(archetypes.mostImprovedDimension(), offer.getMostImprovedDimension());
		assertEquals(scientificOverallScoreOf(archetypes.reference()), offer.getReferenceOverallScore(), KEY_SCORE_TOLERANCE);
		assertEquals(scientificOverallScoreOf(archetypes.better()), offer.getAlternativeOverallScore(), KEY_SCORE_TOLERANCE);
	}

	@Test
	void aVoteOnAnAlternativeIsStoredWithTheOfferOfItsKey() throws SQLException {
		var archetypes = givenTheYoghurtAndTheKefirThatMayStandInForIt();
		var feedbackKey = feedbackKeyOfTheKefir("shopper");

		vote("shopper", feedback(feedbackKey, "USEFUL", "Tastes the same"), 204);

		assertEquals(SHOPPER.getId().asString(), ofTheOnlyFeedback("user_profile_id"));
		assertEquals(CATALOGUE_GR, ofTheOnlyFeedback("catalogue_id"));
		assertEquals(String.valueOf(feedbackKeyService.open(SHOPPER.getId(), new CatalogueIdImpl(CATALOGUE_GR), feedbackKey).id()), ofTheOnlyFeedback("feedback_key_id"));
		assertEquals(fixtures.productId("yoghurt") + "|yoghurt|" + archetypes.reference().asString(),
				ofTheOnlyFeedback("scanned_retailer_product_id, scanned_product_key, reference_archetype_product_id"));
		assertEquals(fixtures.productId("kefir") + "|kefir|" + archetypes.better().asString(),
				ofTheOnlyFeedback("alternative_retailer_product_id, alternative_product_key, alternative_archetype_product_id"));
		assertEquals(String.valueOf(archetypes.substitutability()), ofTheOnlyFeedback("substitutability"));
		assertEquals(archetypes.mostImprovedDimension().name(), ofTheOnlyFeedback("most_improved_dimension"));
		assertEquals(scientificOverallScoreOf(archetypes.reference()), Double.parseDouble(ofTheOnlyFeedback("reference_overall_score")), KEY_SCORE_TOLERANCE);
		assertEquals(scientificOverallScoreOf(archetypes.better()), Double.parseDouble(ofTheOnlyFeedback("alternative_overall_score")), KEY_SCORE_TOLERANCE);
		assertEquals("null", ofTheOnlyFeedback("compass_attempt_id"), "the shopper has no compass attempt");
		assertEquals("true|true", ofTheOnlyFeedback("(assessed_at IS NOT NULL)::text, (recorded_at >= assessed_at)::text"));
		assertEquals("USEFUL|Tastes the same|null", ofTheOnlyFeedback("vote, comment, changed_at"));
	}

	/**
	 * A retailer retries a request whose answer it did not get; it is the same vote, and it changes nothing.
	 */
	@Test
	void theSameVoteTwiceIsOneFeedbackUnchanged() throws SQLException {
		givenTheYoghurtAndTheKefirThatMayStandInForIt();
		var feedbackKey = feedbackKeyOfTheKefir("shopper");

		vote("shopper", feedback(feedbackKey, "USEFUL", "Tastes the same"), 204);
		vote("shopper", feedback(feedbackKey, "USEFUL", "Tastes the same"), 204);

		assertEquals("USEFUL|Tastes the same|null", ofTheOnlyFeedback("vote, comment, changed_at"));
	}

	@Test
	void theOppositeVoteWithTheSameKeyReplacesTheFeedbackCommentIncluded() throws SQLException {
		givenTheYoghurtAndTheKefirThatMayStandInForIt();
		var feedbackKey = feedbackKeyOfTheKefir("shopper");

		vote("shopper", feedback(feedbackKey, "USEFUL", "Tastes the same"), 204);
		vote("shopper", feedback(feedbackKey, "NOT_USEFUL", null), 204);

		assertEquals("NOT_USEFUL|null|true", ofTheOnlyFeedback("vote, comment, (changed_at >= recorded_at)::text"));
	}

	/**
	 * Every assessment hands out new keys, so the votes on the same Alternative on two assessments are both kept.
	 */
	@Test
	void theKeysOfTwoAssessmentsGiveTwoFeedbacks() throws SQLException {
		givenTheYoghurtAndTheKefirThatMayStandInForIt();
		var firstKey = feedbackKeyOfTheKefir("shopper");
		var secondKey = feedbackKeyOfTheKefir("shopper");

		vote("shopper", feedback(firstKey, "USEFUL", null), 204);
		vote("shopper", feedback(secondKey, "NOT_USEFUL", null), 204);

		assertEquals(List.of("NOT_USEFUL", "USEFUL"), fixtures.rows("SELECT vote FROM TH_FEEDBACK_ON_ALTERNATIVE ORDER BY vote"));
	}

	@Test
	void aKeyIssuedToAnotherUserIsForbidden() throws SQLException {
		givenTheYoghurtAndTheKefirThatMayStandInForIt();

		vote("other-shopper", feedback(feedbackKeyOfTheKefir("shopper"), "USEFUL", null), 403);

		assertEquals(List.of(), fixtures.rows("SELECT id FROM TH_FEEDBACK_ON_ALTERNATIVE"));
	}

	@Test
	void aVoteWhoseTokenNamesNoCatalogueIsForbidden() throws SQLException {
		givenTheYoghurtAndTheKefirThatMayStandInForIt();

		vote("shopper-without-catalogue", feedback(feedbackKeyOfTheKefir("shopper"), "USEFUL", null), 403);

		assertEquals(List.of(), fixtures.rows("SELECT id FROM TH_FEEDBACK_ON_ALTERNATIVE"));
	}

	@Test
	void aVoteWithoutAKeyOrAVoteOrWithAnyIllegalValueIsRefused() throws SQLException {
		givenTheYoghurtAndTheKefirThatMayStandInForIt();
		var feedbackKey = feedbackKeyOfTheKefir("shopper");

		as("shopper").contentType(JSON).post(BASE + "/assessment/product/feedback")
				.then().statusCode(400).body("message", equalTo("Required input 'body' is missing."));
		vote("shopper", feedback(null, "USEFUL", null), 400).body("message", equalTo("Required input 'feedbackKey' is missing."));
		vote("shopper", feedback(feedbackKey, null, null), 400).body("message", equalTo("Required input 'vote' is missing."));
		vote("shopper", feedback(feedbackKey, "MAYBE", null), 400).body("message", equalTo("The value of input 'vote' is illegal."));
		vote("shopper", feedback(feedbackKey, "USEFUL", "x".repeat(1001)), 400).body("message", equalTo("The value of input 'comment' is illegal."));
		vote("shopper", feedback("not-a-feedback-key", "USEFUL", null), 400).body("message", equalTo("The value of input 'feedbackKey' is illegal."));
		assertEquals(List.of(), fixtures.rows("SELECT id FROM TH_FEEDBACK_ON_ALTERNATIVE"));
	}

	@Test
	void anAssessmentOffersAnAlternativeAtEachDegreeOfSubstitutabilityTheClosestFirst() throws SQLException {
		var archetypes = anArchetypeWithAnAlternativeAtEveryDegree();
		var alternativeKeys = List.of("closest", "close", "further");
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.classify("yoghurt", "h1", archetypes.reference().asString());
		for (int i = 0; i < alternativeKeys.size(); i++) {
			fixtures.applyProduct(alternativeKeys.get(i), i + 2, "h" + (i + 2), listing(CATALOGUE_GR, true));
			fixtures.classify(alternativeKeys.get(i), "h" + (i + 2), archetypes.alternatives().get(i).asString());
		}

		assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("recommendation", equalTo("RECOMMENDED"))
				.body("alternatives.substitutability", equalTo(List.of(5, 4, 3)))
				.body("alternatives.archetype.id", equalTo(archetypes.alternatives().stream().map(ArchetypeProductId::asString).toList()))
				.body("alternatives.product.productKey", equalTo(alternativeKeys));
	}

	@Test
	void anAlternativeIsNamedInTheLanguageAskedForElseInTheCataloguesPrimaryLanguage() throws SQLException {
		var archetypes = anArchetypeAndOneOfItsPool();
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.applyProduct("kefir", 2, "h2", Map.of("el", "Κεφίρ", "en", "Kefir"), listing(CATALOGUE_GR, true));
		fixtures.classify("yoghurt", "h1", archetypes.reference().asString());
		fixtures.classify("kefir", "h2", archetypes.better().asString());

		assessSingle("shopper", single("yoghurt", "en"), 200)
				.body("alternatives[0].product.name", equalTo("Kefir"))
				.body("alternatives[0].product.language", equalTo("en"));
		assessSingle("shopper", single("yoghurt", "de"), 200)
				.body("alternatives[0].product.name", equalTo("Κεφίρ"))
				.body("alternatives[0].product.language", equalTo("el"));
	}

	/**
	 * The Explanation falls back to English, where the name of the product falls back to the Catalogue's primary
	 * language: the sentences are HowiBuy's own, and English is the language every one of them is written in.
	 */
	@Test
	void anAlternativeNamesTheDimensionItImprovesMostAndExplainsItInTheLanguageAskedForElseInEnglish() throws SQLException {
		var archetypes = givenTheYoghurtAndTheKefirThatMayStandInForIt();

		assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("alternatives[0].mostImprovedDimension", equalTo(archetypes.mostImprovedDimension().name()))
				.body("alternatives[0].explanation", equalTo(Labels.EXPLANATIONS.labelOf(archetypes.mostImprovedDimension(), "el")));
		assessSingle("shopper", single("yoghurt", "de"), 200)
				.body("alternatives[0].explanation", equalTo(Labels.EXPLANATIONS.labelOf(archetypes.mostImprovedDimension(), "en")));
	}

	@Test
	void anArchetypeIsOfferedOnlyWhileAProductOfItIsActivelyListedInTheCatalogue() throws SQLException {
		var archetypes = anArchetypeAndOneOfItsPool();
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.applyProduct("kefir", 2, "h2", listing(CATALOGUE_GR, true));
		fixtures.classify("yoghurt", "h1", archetypes.reference().asString());
		fixtures.classify("kefir", "h2", archetypes.better().asString());

		assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("recommendation", equalTo("RECOMMENDED"))
				.body("alternatives[0].archetype.id", equalTo(archetypes.better().asString()));

		fixtures.applyProduct("kefir", 3, "h2", listing(CATALOGUE_GR, false));

		assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("recommendation", equalTo("NO_ALTERNATIVE"))
				.body("alternatives", equalTo(List.of()));
	}

	@Test
	void anArchetypeListedOnlyInAnotherCatalogueIsNeverOffered() throws SQLException {
		var archetypes = anArchetypeAndOneOfItsPool();
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.applyProduct("kefir", 2, "h2", listing(CATALOGUE_CY, true));
		fixtures.classify("yoghurt", "h1", archetypes.reference().asString());
		fixtures.classify("kefir", "h2", archetypes.better().asString());

		assessSingle("shopper", single("yoghurt", "el"), 200)
				.body("recommendation", equalTo("NO_ALTERNATIVE"))
				.body("alternatives", equalTo(List.of()));
	}

	@Test
	void aBatchIsAnsweredOneOutcomePerKeySentInTheOrderSent() {
		givenProductsOfEveryKind();
		var request = multi("el", "yoghurt", "unknown", "honey", "soap", "feta", "yoghurt");

		as("shopper").contentType(JSON).body(request).post(BASE + "/assessment/product/multi")
				.then()
				.statusCode(200)
				.contentType(JSON)
				.body("assessments.productKey", equalTo(List.of("yoghurt", "unknown", "honey", "soap", "feta", "yoghurt")))
				.body("assessments.type", equalTo(List.of("SUCCESS", "FAILURE_TO_IDENTIFY", "FAILURE_TO_IDENTIFY", "FAILURE_TO_IDENTIFY", "SUCCESS", "SUCCESS")))
				.body("assessments.failureReason", equalTo(Arrays.asList(null, "UNKNOWN_PRODUCT", "NOT_CLASSIFIED", "NO_MATCHING_ARCHETYPE", null, null)));
	}

	@Test
	void aBatchOfTheMostProductsIsAssessedAndOneMoreIsRefused() {
		var keys = new ArrayList<>(Collections.nCopies(400, "unknown"));

		as("shopper").contentType(JSON).body(multi("el", keys.toArray(String[]::new))).post(BASE + "/assessment/product/multi")
				.then().statusCode(200).body("assessments.size()", equalTo(400));
		keys.add("unknown");
		as("shopper").contentType(JSON).body(multi("el", keys.toArray(String[]::new))).post(BASE + "/assessment/product/multi")
				.then().statusCode(400).body("message", equalTo("The value of input 'productKeys' is illegal."));
	}

	@Test
	void anAssessmentWithoutALanguageOrAProductKeyIsRefused() {
		assessSingle("shopper", single("yoghurt", null), 400)
				.body("message", equalTo("Required input 'language' is missing."));
		assessSingle("shopper", single(null, "el"), 400)
				.body("message", equalTo("Required input 'productKey' is missing."));
		as("shopper").contentType(JSON).body(multi(null, "yoghurt")).post(BASE + "/assessment/product/multi")
				.then().statusCode(400).body("message", equalTo("Required input 'language' is missing."));
		as("shopper").contentType(JSON).body(multi("el", "yoghurt", null)).post(BASE + "/assessment/product/multi")
				.then().statusCode(400).body("message", equalTo("Required input 'productKeys' is missing."));
		as("shopper").contentType(JSON).body(Map.of("language", "el")).post(BASE + "/assessment/product/multi")
				.then().statusCode(400).body("message", equalTo("Required input 'productKeys' is missing."));
	}

	@Test
	void anAssessmentWhoseTokenNamesNoCatalogueIsForbidden() {
		assessSingle("shopper-without-catalogue", single("yoghurt", "el"), 403);
		as("shopper-without-catalogue").contentType(JSON).body(multi("el", "yoghurt")).post(BASE + "/assessment/product/multi").then().statusCode(403);
	}

	private record ArchetypePair(
			ArchetypeProductId reference, ArchetypeProductId better, int substitutability, ScoredSustainabilityDimension mostImprovedDimension) {
	}

	private record ArchetypeAndItsAlternatives(ArchetypeProductId reference, List<ArchetypeProductId> alternatives) {
	}

	/**
	 * @return An archetype of the seed data below the Gate, and the first of its Alternatives when every archetype is
	 *         stocked: its only Alternative in a Catalogue that stocks no other archetype
	 */
	private ArchetypePair anArchetypeAndOneOfItsPool() throws SQLException {
		var archetypes = scoredArchetypes();
		Set<ArchetypeProductId> all = seedArchetypes();
		return all.stream().sorted(Comparator.comparing(ArchetypeProductId::asString))
				.flatMap(reference -> archetypes.recommendationFor(reference, ScientificWeights.profile(), all, new Random(0), "en").alternatives().stream()
						.map(alternative -> new ArchetypePair(
								reference, alternative.getArchetype().getId(), alternative.getSubstitutability(), alternative.getMostImprovedDimension())))
				.findFirst()
				.orElseThrow();
	}

	/**
	 * @return An archetype of the seed data with an Alternative at each of the degrees 5, 4 and 3 when every archetype is
	 *         stocked, and those Alternatives, the closest first: its Alternatives in a Catalogue that stocks no other
	 *         archetype
	 */
	private ArchetypeAndItsAlternatives anArchetypeWithAnAlternativeAtEveryDegree() throws SQLException {
		var archetypes = scoredArchetypes();
		Set<ArchetypeProductId> all = seedArchetypes();
		return all.stream().sorted(Comparator.comparing(ArchetypeProductId::asString))
				.map(reference -> new ArchetypeAndItsAlternatives(reference,
						archetypes.recommendationFor(reference, ScientificWeights.profile(), all, new Random(0), "en").alternatives().stream()
								.map(alternative -> alternative.getArchetype().getId())
								.toList()))
				.filter(candidate -> candidate.alternatives().size() == 3)
				.findFirst()
				.orElseThrow();
	}

	/**
	 * @return An archetype of the seed data whose Recommendation is the given one when every archetype is stocked
	 */
	private ArchetypeProductId anArchetypeRecommendedAs(RecommendationType recommendation) throws SQLException {
		var archetypes = scoredArchetypes();
		Set<ArchetypeProductId> all = seedArchetypes();
		return all.stream().sorted(Comparator.comparing(ArchetypeProductId::asString))
				.filter(reference -> archetypes.recommendationFor(reference, ScientificWeights.profile(), all, new Random(0), "en").type() == recommendation)
				.findFirst()
				.orElseThrow();
	}

	/**
	 * The shopper has no compass attempt, so their Weighting Profile is the scientific one.
	 */
	private double scientificOverallScoreOf(ArchetypeProductId archetype) {
		return scoredArchetypes().find(archetype).orElseThrow().overallScore(ScientificWeights.profile());
	}

	private ScoredArchetypes scoredArchetypes() {
		return archetypeCorpus.scoredArchetypes().await().atMost(Duration.ofSeconds(60));
	}

	private Set<ArchetypeProductId> seedArchetypes() throws SQLException {
		return fixtures.rows("SELECT id::text FROM TH_ARCHETYPE_PRODUCT").stream()
				.map(ArchetypeProductIdImpl::new)
				.collect(Collectors.toSet());
	}

	/**
	 * One product of each kind: classified, never classified, matching no archetype, and classified but listed Inactive.
	 */
	private void givenProductsOfEveryKind() {
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.applyProduct("honey", 2, "h2", listing(CATALOGUE_GR, true));
		fixtures.applyProduct("soap", 3, "h3", listing(CATALOGUE_GR, true));
		fixtures.applyProduct("feta", 4, "h4", listing(CATALOGUE_GR, false));
		fixtures.classify("yoghurt", "h1", archetype);
		fixtures.classify("soap", "h3", null);
		fixtures.classify("feta", "h4", archetype);
	}

	private Map<String, Object> classified(String productKey, boolean pending) throws SQLException {
		var diagnostics = noMatchingArchetype(productKey);
		diagnostics.put("pending", pending);
		diagnostics.put("archetypeProductId", archetype);
		diagnostics.put("archetypeProductName", fixtures.rows("SELECT name FROM TH_ARCHETYPE_PRODUCT WHERE id = '" + archetype + "'").getFirst());
		return diagnostics;
	}

	private Map<String, Object> noMatchingArchetype(String productKey) {
		var diagnostics = notClassified(productKey);
		diagnostics.put("classifier", "EXPERT");
		diagnostics.put("needsReview", false);
		diagnostics.put("pending", false);
		diagnostics.put("archetypeProductId", null);
		diagnostics.put("archetypeProductName", null);
		return diagnostics;
	}

	private Map<String, Object> notClassified(String productKey) {
		var diagnostics = new HashMap<String, Object>();
		diagnostics.put("retailerProductId", fixtures.productId(productKey));
		diagnostics.put("classifier", null);
		diagnostics.put("needsReview", null);
		diagnostics.put("pending", null);
		diagnostics.put("archetypeProductId", null);
		diagnostics.put("archetypeProductName", null);
		return diagnostics;
	}

	/**
	 * @return The archetypes of the yoghurt, whose only Alternative is the kefir, both listed in the Greek Catalogue
	 */
	private ArchetypePair givenTheYoghurtAndTheKefirThatMayStandInForIt() throws SQLException {
		var archetypes = anArchetypeAndOneOfItsPool();
		fixtures.applyProduct("yoghurt", 1, "h1", listing(CATALOGUE_GR, true));
		fixtures.applyProduct("kefir", 2, "h2", listing(CATALOGUE_GR, true));
		fixtures.classify("yoghurt", "h1", archetypes.reference().asString());
		fixtures.classify("kefir", "h2", archetypes.better().asString());
		return archetypes;
	}

	/**
	 * @return The Feedback Key of the kefir, from a new assessment of the yoghurt
	 */
	private static String feedbackKeyOfTheKefir(String token) {
		return assessSingle(token, single("yoghurt", "el"), 200)
				.body("alternatives[0].product.productKey", equalTo("kefir"))
				.extract().jsonPath().getString("alternatives[0].feedbackKey");
	}

	/**
	 * @return The columns of the only Feedback stored, joined by {@code |}
	 */
	private String ofTheOnlyFeedback(String columns) throws SQLException {
		var rows = fixtures.rows("SELECT " + columns + " FROM TH_FEEDBACK_ON_ALTERNATIVE");
		assertEquals(1, rows.size(), "one Feedback stored");
		return rows.getFirst();
	}

	private static ValidatableResponse vote(String token, Map<String, Object> request, int expectedStatus) {
		return as(token).contentType(JSON).body(request).post(BASE + "/assessment/product/feedback").then().statusCode(expectedStatus);
	}

	private static Map<String, Object> feedback(String feedbackKey, String vote, String comment) {
		var request = new HashMap<String, Object>();
		request.put("feedbackKey", feedbackKey);
		request.put("vote", vote);
		request.put("comment", comment);
		return request;
	}

	private static ValidatableResponse assessSingle(String token, Map<String, Object> request, int expectedStatus) {
		return as(token).contentType(JSON).body(request).post(BASE + "/assessment/product/single").then().statusCode(expectedStatus);
	}

	private static Map<String, Object> single(String productKey, String language) {
		var request = new HashMap<String, Object>();
		request.put("productKey", productKey);
		request.put("language", language);
		return request;
	}

	private static Map<String, Object> multi(String language, String... productKeys) {
		var request = new HashMap<String, Object>();
		request.put("language", language);
		request.put("productKeys", Arrays.asList(productKeys));
		return request;
	}
}
