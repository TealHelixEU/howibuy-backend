package eu.tealhelix.howibuy.services.v1.impl;

import static eu.tealhelix.common.utils.UniComprehensions.forc;

import java.time.LocalDateTime;
import java.util.Set;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import eu.tealhelix.catalogue.v1.types.CatalogueId;
import eu.tealhelix.common.dao.EntityAlreadyExistsException;
import eu.tealhelix.common.dao.reactive.ReactivePersistenceContextFactory;
import eu.tealhelix.common.dao.reactive.ReactivePersistenceTxContext;
import eu.tealhelix.common.services.authz.TealHelixAuthorization;
import eu.tealhelix.common.services.generic.DateTimeService;
import eu.tealhelix.common.types.Nullable;
import eu.tealhelix.common.types.validation.BadInputValueException;
import eu.tealhelix.common.types.validation.RequiredInputMissingException;
import eu.tealhelix.common.v1.model.User;
import eu.tealhelix.common.v1.types.HasUserId;
import eu.tealhelix.howibuy.dao.FeedbackOnAlternativeDao;
import eu.tealhelix.howibuy.dao.RetailerProductDao;
import eu.tealhelix.howibuy.services.model.Feedback;
import eu.tealhelix.howibuy.services.model.FeedbackKeyContent;
import eu.tealhelix.howibuy.services.model.ImmutableFeedback;
import eu.tealhelix.howibuy.services.model.ImmutableFeedbackOnAlternative;
import eu.tealhelix.howibuy.services.v1.FeedbackOnAlternativeService;
import eu.tealhelix.howibuy.v1.types.FeedbackVote;
import io.smallrye.mutiny.Uni;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ApplicationScoped
public class FeedbackOnAlternativeServiceImpl implements FeedbackOnAlternativeService {
	private static final Logger LOG = LoggerFactory.getLogger(FeedbackOnAlternativeServiceImpl.class);

	private final TealHelixAuthorization authorization;
	private final FeedbackKeyService feedbackKeyService;
	private final ReactivePersistenceContextFactory persistenceContextFactory;
	private final FeedbackOnAlternativeDao feedbackOnAlternativeDao;
	private final RetailerProductDao retailerProductDao;
	private final DateTimeService dateTimeService;

	@Inject
	public FeedbackOnAlternativeServiceImpl(
			TealHelixAuthorization authorization,
			FeedbackKeyService feedbackKeyService,
			ReactivePersistenceContextFactory persistenceContextFactory,
			FeedbackOnAlternativeDao feedbackOnAlternativeDao,
			RetailerProductDao retailerProductDao,
			DateTimeService dateTimeService
	) {
		this.authorization = authorization;
		this.feedbackKeyService = feedbackKeyService;
		this.persistenceContextFactory = persistenceContextFactory;
		this.feedbackOnAlternativeDao = feedbackOnAlternativeDao;
		this.retailerProductDao = retailerProductDao;
		this.dateTimeService = dateTimeService;
	}

	/**
	 * Two first requests with the same key, as a double click sends, may both find no Feedback and both store one. The
	 * database refuses the second, and its request is applied to the first one's Feedback, as a later request would be.
	 * The reading back gets a session of its own, outside that of the refused Feedback, which the session still holds and
	 * would try to store again.
	 */
	@Override
	public Uni<Void> recordFeedback(User user, CatalogueId catalogueId, String feedbackKey, FeedbackVote vote, @Nullable String comment) {
		authorization.requirePerson(user);
		RequiredInputMissingException.throwIfRequiredInputMissing("feedbackKey", feedbackKey);
		RequiredInputMissingException.throwIfRequiredInputMissing("vote", vote);
		BadInputValueException.throwForStringMaxLength("comment", comment, MAX_COMMENT_LENGTH);
		var key = feedbackKeyService.open(user.getId(), catalogueId, feedbackKey);
		var feedback = ImmutableFeedback.builder().vote(vote).comment(comment == null || comment.isBlank() ? null : comment).build();
		var now = dateTimeService.getNow();
		LOG.info("Record Feedback on an Alternative, user: {}, key: {}, scanned product: {}, alternative product: {}", user.getId().asString(), key.id(),
				key.offer().getScannedProductId().asString(), key.offer().getAlternativeProductId().asString());
		return persistenceContextFactory.withTransaction(tx -> forc(
						feedbackOnAlternativeDao.findFeedback(tx, user, key),
						stored -> stored
								.map(storedFeedback -> change(tx, user, key, storedFeedback, feedback, now))
								.orElseGet(() -> storeFirst(tx, user, catalogueId, key, feedback, now))))
				.onFailure(EntityAlreadyExistsException.class)
				.recoverWithUni(() -> persistenceContextFactory.withTransaction(tx -> forc(
						feedbackOnAlternativeDao.findFeedback(tx, user, key),
						stored -> change(tx, user, key, stored.orElseThrow(() -> new IllegalStateException(
								"Feedback vanished after its storing was refused as a duplicate, user: " + user.getId().asString() + ", key: " + key.id())), feedback, now))));
	}

	/**
	 * Store the user's first Feedback with the key, with the Retailer's keys of its products, which name the products once
	 * they have left HowiBuy.
	 */
	private Uni<Void> storeFirst(ReactivePersistenceTxContext tx, User user, CatalogueId catalogueId, FeedbackKeyContent key, Feedback feedback, LocalDateTime recordedAt) {
		var scannedProductId = key.offer().getScannedProductId();
		var alternativeProductId = key.offer().getAlternativeProductId();
		return forc(
				retailerProductDao.findProductKeys(tx, Set.of(scannedProductId, alternativeProductId)),
				productKeys -> feedbackOnAlternativeDao.store(tx, ImmutableFeedbackOnAlternative.builder()
						.userId(user.getId())
						.catalogueId(catalogueId)
						.key(key)
						.scannedProductKey(productKeys.get(scannedProductId))
						.alternativeProductKey(productKeys.get(alternativeProductId))
						.feedback(feedback)
						.recordedAt(recordedAt)
						.build()));
	}

	/**
	 * Replace the stored Feedback with the one requested, unless they are the same.
	 */
	private Uni<Void> change(ReactivePersistenceTxContext tx, HasUserId userId, FeedbackKeyContent key, Feedback stored, Feedback feedback, LocalDateTime changedAt) {
		if (stored.equals(feedback)) {
			return Uni.createFrom().voidItem();
		} else {
			return feedbackOnAlternativeDao.changeFeedback(tx, userId, key, feedback, changedAt);
		}
	}
}
