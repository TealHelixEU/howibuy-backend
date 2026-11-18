package eu.tealhelix.howibuy.services.v1.labels;

import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;

import eu.tealhelix.howibuy.v1.types.Badge;
import eu.tealhelix.howibuy.v1.types.BasketMatch;
import eu.tealhelix.howibuy.v1.types.ScoredSustainabilityDimension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The labels of the constants of an enum, shown to the user, in a {@code .properties} resource bundle keyed by the
 * constant names. The bundle files sit in this package, one bundle per set of labels
 * ({@code <Name>Labels[_xx].properties}); the root bundle holds English. The business people supply the wording. Each
 * bundle is read through one constant of this class, shared by everything that shows its labels.
 * <p>
 * English stands in for a language with no bundle of its own, and for a constant a bundle does not translate, which is
 * logged as a warning.
 *
 * @param <E> the enum whose constants are labelled
 */
public final class Labels<E extends Enum<E>> {
	private static final Logger LOG = LoggerFactory.getLogger(Labels.class);

	/**
	 * Property-file bundles only, and no fall-back to the server's default locale: an unresolved language drops to the
	 * root (English) bundle, never to whatever locale the JVM happens to run in.
	 */
	private static final ResourceBundle.Control CONTROL =
			ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

	/**
	 * The labels of the Basket Matches.
	 */
	public static final Labels<BasketMatch> BASKET_MATCHES = new Labels<>(Labels.class.getPackageName() + ".BasketMatchLabels");
	/**
	 * The labels of the Badges.
	 */
	public static final Labels<Badge> BADGES = new Labels<>(Labels.class.getPackageName() + ".BadgeLabels");
	/**
	 * The Explanations of the Alternatives, each naming the Most Improved Dimension.
	 */
	public static final Labels<ScoredSustainabilityDimension> EXPLANATIONS =
			new Labels<>(Labels.class.getPackageName() + ".ExplanationLabels");

	private final String bundleBaseName;

	/**
	 * @param bundleBaseName the fully qualified base name of the bundle, as {@link ResourceBundle#getBundle} takes it
	 */
	Labels(String bundleBaseName) {
		this.bundleBaseName = bundleBaseName;
	}

	/**
	 * The label of {@code constant} in {@code language} (an ISO 639-1 code), English if there is no translation.
	 */
	public String labelOf(E constant, String language) {
		var bundle = ResourceBundle.getBundle(bundleBaseName, Locale.of(language), CONTROL);
		if (isTranslation(bundle, language) && ((PropertyResourceBundle) bundle).handleGetObject(constant.name()) == null) {
			LOG.warn("Label not translated, falling back to English, bundle, language and key: {} {} {}", bundleBaseName, language, constant.name());
		}
		return bundle.getString(constant.name());
	}

	/**
	 * Whether the bundle resolved is the one of the language rather than the English root.
	 */
	private static boolean isTranslation(ResourceBundle bundle, String language) {
		return !bundle.getLocale().equals(Locale.ROOT) && bundle.getLocale().getLanguage().equals(language);
	}
}
