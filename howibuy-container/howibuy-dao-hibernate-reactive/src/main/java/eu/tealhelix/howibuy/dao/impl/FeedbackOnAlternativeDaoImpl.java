package eu.tealhelix.howibuy.dao.impl;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import eu.tealhelix.common.dao.EntityAlreadyExistsException;
import eu.tealhelix.common.dao.reactive.ReactivePersistenceContext;
import eu.tealhelix.common.dao.reactive.ReactivePersistenceTxContext;
import eu.tealhelix.common.types.entity.NotFoundException;
import eu.tealhelix.common.v1.types.HasUserId;
import eu.tealhelix.howibuy.dao.FeedbackOnAlternativeDao;
import eu.tealhelix.howibuy.dao.jpa.FeedbackOnAlternativeEntity;
import eu.tealhelix.howibuy.dao.jpa.FeedbackOnAlternativeEntity_;
import eu.tealhelix.howibuy.services.model.Feedback;
import eu.tealhelix.howibuy.services.model.FeedbackKeyContent;
import eu.tealhelix.howibuy.services.model.FeedbackOnAlternative;
import eu.tealhelix.howibuy.services.model.ImmutableFeedback;
import io.smallrye.mutiny.Uni;
import org.hibernate.exception.ConstraintViolationException;

@ApplicationScoped
public class FeedbackOnAlternativeDaoImpl implements FeedbackOnAlternativeDao {
	private static final String UNIQUE_IDENTITY_CONSTRAINT = "UQ_TH_FEEDBACK_ON_ALTERNATIVE__USER_SCANNED_ALTERNATIVE_KEY_ID";

	/**
	 * Reads the columns rather than the entity, so that the session holds no Feedback that a change would leave stale.
	 */
	@Override
	public Uni<Optional<Feedback>> findFeedback(ReactivePersistenceContext em, HasUserId userId, FeedbackKeyContent key) {
		var cb = em.getCriteriaBuilder();
		var q = cb.createTupleQuery();
		var feedback = q.from(FeedbackOnAlternativeEntity.class);
		var vote = feedback.get(FeedbackOnAlternativeEntity_.vote);
		var comment = feedback.get(FeedbackOnAlternativeEntity_.comment);
		q.select(cb.tuple(vote, comment));
		q.where(identity(cb, feedback, userId, key));
		return em.createQuery(q).getSingleOptionalResult()
				.map(row -> row.map(tuple -> (Feedback) ImmutableFeedback.builder().vote(tuple.get(vote)).comment(tuple.get(comment)).build()));
	}

	@Override
	public Uni<Void> store(ReactivePersistenceTxContext tx, FeedbackOnAlternative feedback) {
		return tx.persist(toEntity(feedback))
				.flatMap(tx::flush)
				.onFailure(FeedbackOnAlternativeDaoImpl::violatesUniqueIdentity)
				.transform(e -> new EntityAlreadyExistsException("The user has voted with the Feedback Key already, user: " + feedback.getUserId().asString() + ", key: "
						+ feedback.getKey().id(), e))
				.replaceWithVoid();
	}

	private static boolean violatesUniqueIdentity(Throwable e) {
		return e instanceof ConstraintViolationException cve && UNIQUE_IDENTITY_CONSTRAINT.equalsIgnoreCase(cve.getConstraintName());
	}

	@Override
	public Uni<Void> changeFeedback(ReactivePersistenceTxContext tx, HasUserId userId, FeedbackKeyContent key, Feedback feedback, LocalDateTime changedAt) {
		var cb = tx.getCriteriaBuilder();
		var u = cb.createCriteriaUpdate(FeedbackOnAlternativeEntity.class);
		var stored = u.from(FeedbackOnAlternativeEntity.class);
		u.set(stored.get(FeedbackOnAlternativeEntity_.vote), feedback.getVote());
		u.set(stored.get(FeedbackOnAlternativeEntity_.comment), feedback.getComment());
		u.set(stored.get(FeedbackOnAlternativeEntity_.changedAt), changedAt);
		u.where(identity(cb, stored, userId, key));
		return tx.createUpdate(u).execute().invoke(updated -> {
			if (updated == 0) throw new NotFoundException("The user has not voted with the Feedback Key, user: " + userId.getId().asString() + ", key: " + key.id());
		}).replaceWithVoid();
	}

	/**
	 * The identity of the user's Feedback with a key: the user, the key's id and the scanned and Alternative products of
	 * the key's offer.
	 */
	private static Predicate identity(CriteriaBuilder cb, Root<FeedbackOnAlternativeEntity> feedback, HasUserId userId, FeedbackKeyContent key) {
		return cb.and(
				cb.equal(feedback.get(FeedbackOnAlternativeEntity_.userProfileId), userId.getId().asUuid()),
				cb.equal(feedback.get(FeedbackOnAlternativeEntity_.scannedRetailerProductId), key.offer().getScannedProductId().asUuid()),
				cb.equal(feedback.get(FeedbackOnAlternativeEntity_.alternativeRetailerProductId), key.offer().getAlternativeProductId().asUuid()),
				cb.equal(feedback.get(FeedbackOnAlternativeEntity_.feedbackKeyId), key.id()));
	}

	/**
	 * The time of the assessment is stored in the server's time zone, as every time.
	 */
	private static FeedbackOnAlternativeEntity toEntity(FeedbackOnAlternative feedback) {
		var offer = feedback.getKey().offer();
		var entity = new FeedbackOnAlternativeEntity();
		entity.setId(UUID.randomUUID());
		entity.setUserProfileId(feedback.getUserId().asUuid());
		entity.setCatalogueId(feedback.getCatalogueId().asString());
		entity.setFeedbackKeyId(feedback.getKey().id());
		entity.setScannedRetailerProductId(offer.getScannedProductId().asUuid());
		entity.setScannedProductKey(feedback.getScannedProductKey() != null ? feedback.getScannedProductKey().asString() : null);
		entity.setReferenceArchetypeProductId(offer.getReferenceProductId().asUuid());
		entity.setAlternativeRetailerProductId(offer.getAlternativeProductId().asUuid());
		entity.setAlternativeProductKey(feedback.getAlternativeProductKey() != null ? feedback.getAlternativeProductKey().asString() : null);
		entity.setAlternativeArchetypeProductId(offer.getAlternativeArchetypeId().asUuid());
		entity.setSubstitutability((short) offer.getSubstitutability());
		entity.setMostImprovedDimension(offer.getMostImprovedDimension());
		entity.setReferenceOverallScore(offer.getReferenceOverallScore());
		entity.setAlternativeOverallScore(offer.getAlternativeOverallScore());
		entity.setCompassAttemptId(offer.getCompassAttemptId());
		entity.setAssessedAt(LocalDateTime.ofInstant(offer.getAssessedAt(), ZoneId.systemDefault()));
		entity.setRecordedAt(feedback.getRecordedAt());
		entity.setVote(feedback.getFeedback().getVote());
		entity.setComment(feedback.getFeedback().getComment());
		return entity;
	}
}
