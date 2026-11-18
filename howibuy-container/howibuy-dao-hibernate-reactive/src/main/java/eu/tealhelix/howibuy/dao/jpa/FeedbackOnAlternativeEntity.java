package eu.tealhelix.howibuy.dao.jpa;

import static jakarta.persistence.EnumType.STRING;

import java.time.LocalDateTime;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import eu.tealhelix.howibuy.v1.types.FeedbackVote;
import eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension;

@Entity
@Table(name = "TH_FEEDBACK_ON_ALTERNATIVE")
public class FeedbackOnAlternativeEntity {
	@Id
	@Column(name = "id")
	private UUID id;

	@Column(name = "user_profile_id")
	private UUID userProfileId;

	@Column(name = "catalogue_id")
	private String catalogueId;

	@Column(name = "feedback_key_id")
	private int feedbackKeyId;

	@Column(name = "scanned_retailer_product_id")
	private UUID scannedRetailerProductId;

	@Column(name = "scanned_product_key")
	private String scannedProductKey;

	@Column(name = "reference_archetype_product_id")
	private UUID referenceArchetypeProductId;

	@Column(name = "alternative_retailer_product_id")
	private UUID alternativeRetailerProductId;

	@Column(name = "alternative_product_key")
	private String alternativeProductKey;

	@Column(name = "alternative_archetype_product_id")
	private UUID alternativeArchetypeProductId;

	@Column(name = "substitutability")
	private short substitutability;

	@Column(name = "most_improved_dimension")
	@Enumerated(STRING)
	private ScoredSustainabilityDimension mostImprovedDimension;

	@Column(name = "reference_overall_score")
	private double referenceOverallScore;

	@Column(name = "alternative_overall_score")
	private double alternativeOverallScore;

	@Column(name = "compass_attempt_id")
	private UUID compassAttemptId;

	@Column(name = "assessed_at")
	private LocalDateTime assessedAt;

	@Column(name = "recorded_at")
	private LocalDateTime recordedAt;

	@Column(name = "changed_at")
	private LocalDateTime changedAt;

	@Column(name = "vote")
	@Enumerated(STRING)
	private FeedbackVote vote;

	@Column(name = "comment")
	private String comment;

	public UUID getId() {
		return id;
	}

	public void setId(UUID id) {
		this.id = id;
	}

	public UUID getUserProfileId() {
		return userProfileId;
	}

	public void setUserProfileId(UUID userProfileId) {
		this.userProfileId = userProfileId;
	}

	public String getCatalogueId() {
		return catalogueId;
	}

	public void setCatalogueId(String catalogueId) {
		this.catalogueId = catalogueId;
	}

	public int getFeedbackKeyId() {
		return feedbackKeyId;
	}

	public void setFeedbackKeyId(int feedbackKeyId) {
		this.feedbackKeyId = feedbackKeyId;
	}

	public UUID getScannedRetailerProductId() {
		return scannedRetailerProductId;
	}

	public void setScannedRetailerProductId(UUID scannedRetailerProductId) {
		this.scannedRetailerProductId = scannedRetailerProductId;
	}

	public String getScannedProductKey() {
		return scannedProductKey;
	}

	public void setScannedProductKey(String scannedProductKey) {
		this.scannedProductKey = scannedProductKey;
	}

	public UUID getReferenceArchetypeProductId() {
		return referenceArchetypeProductId;
	}

	public void setReferenceArchetypeProductId(UUID referenceArchetypeProductId) {
		this.referenceArchetypeProductId = referenceArchetypeProductId;
	}

	public UUID getAlternativeRetailerProductId() {
		return alternativeRetailerProductId;
	}

	public void setAlternativeRetailerProductId(UUID alternativeRetailerProductId) {
		this.alternativeRetailerProductId = alternativeRetailerProductId;
	}

	public String getAlternativeProductKey() {
		return alternativeProductKey;
	}

	public void setAlternativeProductKey(String alternativeProductKey) {
		this.alternativeProductKey = alternativeProductKey;
	}

	public UUID getAlternativeArchetypeProductId() {
		return alternativeArchetypeProductId;
	}

	public void setAlternativeArchetypeProductId(UUID alternativeArchetypeProductId) {
		this.alternativeArchetypeProductId = alternativeArchetypeProductId;
	}

	public short getSubstitutability() {
		return substitutability;
	}

	public void setSubstitutability(short substitutability) {
		this.substitutability = substitutability;
	}

	public ScoredSustainabilityDimension getMostImprovedDimension() {
		return mostImprovedDimension;
	}

	public void setMostImprovedDimension(ScoredSustainabilityDimension mostImprovedDimension) {
		this.mostImprovedDimension = mostImprovedDimension;
	}

	public double getReferenceOverallScore() {
		return referenceOverallScore;
	}

	public void setReferenceOverallScore(double referenceOverallScore) {
		this.referenceOverallScore = referenceOverallScore;
	}

	public double getAlternativeOverallScore() {
		return alternativeOverallScore;
	}

	public void setAlternativeOverallScore(double alternativeOverallScore) {
		this.alternativeOverallScore = alternativeOverallScore;
	}

	public UUID getCompassAttemptId() {
		return compassAttemptId;
	}

	public void setCompassAttemptId(UUID compassAttemptId) {
		this.compassAttemptId = compassAttemptId;
	}

	public LocalDateTime getAssessedAt() {
		return assessedAt;
	}

	public void setAssessedAt(LocalDateTime assessedAt) {
		this.assessedAt = assessedAt;
	}

	public LocalDateTime getRecordedAt() {
		return recordedAt;
	}

	public void setRecordedAt(LocalDateTime recordedAt) {
		this.recordedAt = recordedAt;
	}

	public LocalDateTime getChangedAt() {
		return changedAt;
	}

	public void setChangedAt(LocalDateTime changedAt) {
		this.changedAt = changedAt;
	}

	public FeedbackVote getVote() {
		return vote;
	}

	public void setVote(FeedbackVote vote) {
		this.vote = vote;
	}

	public String getComment() {
		return comment;
	}

	public void setComment(String comment) {
		this.comment = comment;
	}
}
