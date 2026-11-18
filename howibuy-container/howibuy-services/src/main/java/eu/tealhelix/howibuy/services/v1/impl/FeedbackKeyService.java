package eu.tealhelix.howibuy.services.v1.impl;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import java.util.stream.Stream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import eu.tealhelix.catalogue.v1.types.CatalogueId;
import eu.tealhelix.common.services.generic.DateTimeService;
import eu.tealhelix.common.types.authorization.NotAuthorizedException;
import eu.tealhelix.common.types.validation.BadInputValueException;
import eu.tealhelix.common.v1.types.UserId;
import eu.tealhelix.howibuy.services.model.AlternativeOffer;
import eu.tealhelix.howibuy.services.model.FeedbackKeyContent;
import eu.tealhelix.howibuy.services.model.ImmutableAlternativeOffer;
import eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension;
import eu.tealhelix.howibuy.v1.types.impl.ArchetypeProductIdImpl;
import eu.tealhelix.howibuy.v1.types.impl.RetailerProductIdImpl;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Issues the Feedback Key of an offered Alternative and opens it again when the retailer sends it back with a vote.
 * <p>
 * A key is a fixed-width record of the offer, then the first 16 bytes of its HMAC-SHA256, in base64url without
 * padding: 110 bytes, 147 characters.
 * <pre>
 * Offset Bytes Content
 *  0      1    Format version, 1
 *  1      4    The key's own id, random
 *  5     16    The scanned product
 * 21     16    The Reference Product
 * 37     16    The Alternative's archetype
 * 53     16    The Alternative's product
 * 69     16    The compass attempt, all zeros for none
 * 85      4    When the assessment was made, epoch seconds, unsigned
 * 89      1    The Substitutability (bits 7–4) and the code of the Most Improved Dimension (bits 3–0)
 * 90      2    The Reference Product's scientific Overall Score, round(score × 65535), unsigned
 * 92      2    The Alternative's scientific Overall Score, the same way
 * 94     16    The signature
 * </pre>
 * The Most Improved Dimension has a code fixed by the format, not by the order of the enum: 1 {@code ENVIRONMENT},
 * 2 {@code ANIMAL_WELFARE}, 3 {@code SOCIO_ECONOMIC}, 4 {@code HEALTH}. Code 0 is unused, so that a dimension left out
 * never reads back as one.
 * <p>
 * The signature also covers the user and the Catalogue the key was issued to, which the key does not carry, so a key
 * opens only for them. The key is signed, not encrypted: whoever holds it can read the ids in it.
 */
@ApplicationScoped
public class FeedbackKeyService {
	public static final String KEY_SECRET_KEY = "config.feedback.keySecret";
	public static final String KEY_VALIDITY_KEY = "config.feedback.keyValidityInSeconds";

	private static final String FEEDBACK_KEY = "feedbackKey";
	private static final String MAC_ALGORITHM = "HmacSHA256";
	private static final int MIN_SECRET_BYTES = 32;
	private static final byte VERSION = 1;
	private static final int RECORD_BYTES = 94;
	private static final int SIGNATURE_BYTES = 16;
	private static final int KEY_BYTES = RECORD_BYTES + SIGNATURE_BYTES;
	/**
	 * A score is stored as a 16-bit fixed-point number. A byte would be too coarse: an Alternative a little better than
	 * its Reference Product could read back with the same score.
	 */
	private static final double SCORE_SCALE = 0xFFFF;
	private static final UUID NO_ATTEMPT = new UUID(0L, 0L);

	private final DateTimeService dateTimeService;
	private final SecretKeySpec secret;
	private final long keyValidityInSeconds;
	private final SecureRandom random = new SecureRandom();

	@Inject
	public FeedbackKeyService(
			DateTimeService dateTimeService,
			@ConfigProperty(name = KEY_SECRET_KEY) String keySecret,
			@ConfigProperty(name = KEY_VALIDITY_KEY) long keyValidityInSeconds
	) {
		// the secret is checked before the object is constructed, so that a bad one leaves no partly built object behind
		this.secret = new SecretKeySpec(decodeSecret(keySecret), MAC_ALGORITHM);
		super();
		this.dateTimeService = dateTimeService;
		this.keyValidityInSeconds = keyValidityInSeconds;
	}

	/**
	 * Creates the bean as the application starts, so that a bad secret stops the application rather than the first
	 * assessment.
	 */
	void checkSecretOnStartup(@Observes @Initialized(ApplicationScoped.class) Object event) {
		// the constructor checks it
	}

	/**
	 * @param userId      The user the Alternative is offered to
	 * @param catalogueId The Catalogue the user was assessing in
	 * @param offer       The offered Alternative
	 * @return A new key for the offer, with an id of its own
	 * @throws IllegalArgumentException When a score is outside [0, 1], or the Substitutability outside [0, 15]
	 */
	public String issue(UserId userId, CatalogueId catalogueId, AlternativeOffer offer) {
		var key = ByteBuffer.allocate(KEY_BYTES)
				.put(VERSION)
				.putInt(random.nextInt());
		putUuid(key, offer.getScannedProductId().asUuid());
		putUuid(key, offer.getReferenceProductId().asUuid());
		putUuid(key, offer.getAlternativeArchetypeId().asUuid());
		putUuid(key, offer.getAlternativeProductId().asUuid());
		putUuid(key, offer.getCompassAttemptId() == null ? NO_ATTEMPT : offer.getCompassAttemptId());
		key.putInt((int) offer.getAssessedAt().getEpochSecond())
				.put(substitutabilityAndDimension(offer))
				.putShort(fixedPoint(offer.getReferenceOverallScore()))
				.putShort(fixedPoint(offer.getAlternativeOverallScore()))
				.put(signature(key.array(), userId, catalogueId));
		return Base64.getUrlEncoder().withoutPadding().encodeToString(key.array());
	}

	/**
	 * @param userId      The user who votes
	 * @param catalogueId The Catalogue of the vote's token
	 * @param feedbackKey A key that {@link #issue} returned
	 * @return The key's id and the offer it was issued for
	 * @throws BadInputValueException When the key is malformed or has expired
	 * @throws NotAuthorizedException When the key was not issued to this user in this Catalogue, or was changed
	 * @throws IllegalStateException  When a key that HowiBuy signed names no known Most Improved Dimension, a bug
	 */
	public FeedbackKeyContent open(UserId userId, CatalogueId catalogueId, String feedbackKey) {
		var bytes = decodeKey(feedbackKey);
		if (!MessageDigest.isEqual(signature(bytes, userId, catalogueId), Arrays.copyOfRange(bytes, RECORD_BYTES, KEY_BYTES))) {
			throw new NotAuthorizedException("The Feedback Key was not issued to this user in this Catalogue, user: " + userId.asString());
		}

		var key = ByteBuffer.wrap(bytes, 1, RECORD_BYTES - 1);
		int id = key.getInt();
		var builder = ImmutableAlternativeOffer.builder()
				.scannedProductId(new RetailerProductIdImpl(getUuid(key).toString()))
				.referenceProductId(new ArchetypeProductIdImpl(getUuid(key).toString()))
				.alternativeArchetypeId(new ArchetypeProductIdImpl(getUuid(key).toString()))
				.alternativeProductId(new RetailerProductIdImpl(getUuid(key).toString()))
				.compassAttemptId(attemptId(getUuid(key)))
				.assessedAt(Instant.ofEpochSecond(Integer.toUnsignedLong(key.getInt())));
		int substitutabilityAndDimension = Byte.toUnsignedInt(key.get());
		var offer = builder
				.substitutability(substitutabilityAndDimension >>> 4)
				.mostImprovedDimension(dimensionOf(substitutabilityAndDimension & 0x0F))
				.referenceOverallScore(Short.toUnsignedInt(key.getShort()) / SCORE_SCALE)
				.alternativeOverallScore(Short.toUnsignedInt(key.getShort()) / SCORE_SCALE)
				.build();
		long age = dateTimeService.currentTimeMillis() / 1000 - offer.getAssessedAt().getEpochSecond();
		if (age > keyValidityInSeconds) {
			throw BadInputValueException.fromInputNameAndHint(FEEDBACK_KEY, "The Feedback Key has expired");
		}
		return new FeedbackKeyContent(id, offer);
	}

	private static byte[] decodeSecret(String keySecret) {
		var bytes = Base64.getUrlDecoder().decode(keySecret);
		if (bytes.length < MIN_SECRET_BYTES) {
			throw new IllegalArgumentException("The secret of the Feedback Keys must be at least " + MIN_SECRET_BYTES + " bytes, base64url, config: " + KEY_SECRET_KEY);
		}
		return bytes;
	}

	/**
	 * The bytes of a key of the format of this class, checked for their shape only.
	 */
	private static byte[] decodeKey(String feedbackKey) {
		byte[] bytes;
		try {
			bytes = Base64.getUrlDecoder().decode(feedbackKey);
		} catch (IllegalArgumentException e) {
			throw notAFeedbackKey();
		}
		if (bytes.length != KEY_BYTES || bytes[0] != VERSION) throw notAFeedbackKey();
		return bytes;
	}

	private static BadInputValueException notAFeedbackKey() {
		return BadInputValueException.fromInputNameAndHint(FEEDBACK_KEY, "Not a Feedback Key");
	}

	/**
	 * The signature of the record of a key, issued to a user in a Catalogue. Each of the two ids is followed by a zero
	 * byte, which neither can contain, so that no other pair of ids signs the same.
	 */
	private byte[] signature(byte[] key, UserId userId, CatalogueId catalogueId) {
		try {
			var mac = Mac.getInstance(MAC_ALGORITHM);
			mac.init(secret);
			mac.update(key, 0, RECORD_BYTES);
			mac.update(userId.asString().getBytes(UTF_8));
			mac.update((byte) 0);
			mac.update(catalogueId.asString().getBytes(UTF_8));
			mac.update((byte) 0);
			return Arrays.copyOf(mac.doFinal(), SIGNATURE_BYTES);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("Cannot sign a Feedback Key with " + MAC_ALGORITHM, e);
		}
	}

	/**
	 * The Substitutability in the high nibble, the code of the Most Improved Dimension in the low one.
	 */
	private static byte substitutabilityAndDimension(AlternativeOffer offer) {
		int substitutability = offer.getSubstitutability();
		if (substitutability < 0 || substitutability > 0x0F) throw new IllegalArgumentException("A Substitutability must be within [0, 15], substitutability: " + substitutability);
		return (byte) (substitutability << 4 | codeOf(offer.getMostImprovedDimension()));
	}

	private static int codeOf(ScoredSustainabilityDimension dimension) {
		return switch (dimension) {
			case ENVIRONMENT -> 1;
			case ANIMAL_WELFARE -> 2;
			case SOCIO_ECONOMIC -> 3;
			case HEALTH -> 4;
		};
	}

	private static ScoredSustainabilityDimension dimensionOf(int code) {
		return Stream.of(ScoredSustainabilityDimension.values())
				.filter(dimension -> codeOf(dimension) == code)
				.findFirst()
				.orElseThrow(() -> new IllegalStateException("A signed Feedback Key names no known Most Improved Dimension, code: " + code));
	}

	private static short fixedPoint(double score) {
		if (!(score >= 0.0 && score <= 1.0)) throw new IllegalArgumentException("An Overall Score must be within [0, 1], score: " + score);
		return (short) Math.round(score * SCORE_SCALE);
	}

	private static void putUuid(ByteBuffer key, UUID uuid) {
		key.putLong(uuid.getMostSignificantBits()).putLong(uuid.getLeastSignificantBits());
	}

	private static UUID getUuid(ByteBuffer key) {
		return new UUID(key.getLong(), key.getLong());
	}

	private static UUID attemptId(UUID uuid) {
		return NO_ATTEMPT.equals(uuid) ? null : uuid;
	}
}
