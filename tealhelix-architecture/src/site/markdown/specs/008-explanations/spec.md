# Explanations

Status: draft

Domain vocabulary follows the project glossary (`tealhelix-architecture/src/site/markdown/CONTEXT.md`, section
"Product Sustainability Assessment").

## Problem Statement

As a retailer's customer, I am offered up to three Alternatives, each with a scientific Overall Score higher than the
product I scanned, but nothing tells me in what way it is better. A single number does not say whether the
Alternative is kinder to animals, lighter on the environment, or simply has a better Nutri-Score, and that is what
decides whether I care.

## Solution

Each Alternative names the **Most Improved Dimension**: the Scored Sustainability Dimension whose Normalised Score
rises most from the Reference Product to the Alternative. It also carries an **Explanation**, a short sentence that
names that dimension to the user in the language of the request, such as "Biggest improvement in animal welfare". The
sentences sit in one `.properties` file per language, one sentence per dimension, so that the partners can reword or
translate each of them on its own.

The Feedback Key carries the Most Improved Dimension too, so that a vote is stored with what the Alternative said of
itself.

## User Stories

1. As a retailer's customer, I want each Alternative to tell me in a few words in what way it is better than what I
   scanned, in my language.
2. As a retailer, I want the dimension as a fixed value next to the sentence, to show my own icon or colour for it
   without parsing translated text.
3. As a partner, I want to reword or translate each sentence on its own, without touching code.
4. As a researcher, I want each vote on an Alternative stored with the dimension its Explanation named.
5. As a retailer's customer, I want the same scan to explain the same Alternative the same way every time.

## Implementation Decisions

### API (version 0.5.0)

Version 0.5.0 is not released yet (`v0.1.0` shipped 0.4.0), so the Explanations join it rather than open 0.6.0.

`AlternativeForProduct` (`howibuy-model`) gains two fields, always set, side by side as `basketMatch` and
`basketMatchLabel` are on the basket's outcome:

- `ScoredSustainabilityDimension getMostImprovedDimension()`;
- `String getExplanation()`.

```json
"mostImprovedDimension": "ANIMAL_WELFARE",
"explanation": "Biggest improvement in animal welfare"
```

Descriptions in `openapi.yaml`:

- `mostImprovedDimension`: The sustainability dimension in which the alternative improves most on the assessed
  product: the one whose normalised score rises most. Of two that rise equally, the one the user's compass weighs more,
  then the first by name.
- `explanation`: A short sentence naming `mostImprovedDimension` to the user, in the language of the request; English
  where there is no translation. Meant for display: its wording may change at any time, so act on
  `mostImprovedDimension` instead.

### The Most Improved Dimension

The dimension whose Normalised Score rises most, the Alternative's less the Reference Product's, weighted by no profile.
It is always a rise: the Alternative's scientific Overall Score is strictly higher, and every scientific weight is
positive, so at least one dimension rises. Ties are settled in order by:

1. the larger rise, compared as plain `double`s, with no tolerance: two rises that look equal in decimal may differ in
   their last bit, and the larger one then wins consistently;
2. the larger weight of the dimension in the user's personal Weighting Profile. A user without a completed compass
   Attempt has the scientific profile, whose weights are all equal, so this step settles nothing for them;
3. the enum constant's name, alphabetically: `ANIMAL_WELFARE`, `ENVIRONMENT`, `HEALTH`, `SOCIO_ECONOMIC`. This is not
   the declaration order of `ScoredSustainabilityDimension`.

No random number is drawn, so the same user scanning the same product gets the same Explanation (ADR 0007) and the
draws of the Alternatives are unchanged.

Where it is computed:

- `ScoredProduct` (`sustainability-scoring`) gains `mostImprovedDimensionOver(ScoredProduct reference, WeightProfile
  personalProfile)`, beside `overallScore`.
- The engine's `Alternative` record gains `ScoredSustainabilityDimension mostImprovedDimension`. `SubstitutionSearch`
  fills it in for each product drawn, since it already holds the Reference Product and the personal profile.
- `ScoredArchetypes.alternative` copies it to `AlternativeForProduct` and sets the Explanation.

### The Explanation

`ScoredArchetypes` builds each `AlternativeForProduct`, so it needs the request's language, just as it already needs
the request's Weighting Profile and random source. Both new fields are mandatory, so they are set when the Alternative
is built rather than added later, as the product and the Feedback Key are. The language therefore goes through
`SingleProductAssessor.assessOne` to `ScoredArchetypes.recommendationFor`.

The sentence is `Labels.EXPLANATIONS.labelOf(dimension, language)`: English for a language without a file, and a
logged warning for a key missing from a file that exists.

### The Sentences

`ExplanationLabels.properties` (English, the root, and so the fallback of every language without a file of its own):

```properties
ANIMAL_WELFARE=Biggest improvement in animal welfare
ENVIRONMENT=Biggest improvement in environmental impact
# HEALTH is worded as the Nutri-Score, not as health, on purpose ...
HEALTH=Biggest improvement in Nutri-Score
SOCIO_ECONOMIC=Biggest improvement in social and economic impact
```

`ExplanationLabels_el.properties`, a draft that Nikos checks in code review:

```properties
ANIMAL_WELFARE=Μεγαλύτερη βελτίωση στην καλή διαβίωση των ζώων
ENVIRONMENT=Μεγαλύτερη βελτίωση στο περιβαλλοντικό αποτύπωμα
HEALTH=Μεγαλύτερη βελτίωση στο Nutri-Score
SOCIO_ECONOMIC=Μεγαλύτερη βελτίωση στον κοινωνικό και οικονομικό αντίκτυπο
```

- The sentences are comparative, never superlative. The fact is relative to the scanned product, and "Most beneficial
  for animal welfare" would claim more than that: pork may improve most on beef in animal welfare without being "most
  beneficial" for it.
- Each sentence is whole, with no `{0}` placeholder, so that each language can use its own grammar.
- **HEALTH names the Nutri-Score.** EU Regulation 1924/2006 allows a reference to a food's general benefit for health
  only when it comes with a specific authorised health claim (Art. 10(3)), and allows comparative claims only between
  foods of the same category (Art. 9). Alternatives may come from another category. The Health dimension *is* the
  Nutri-Score Points, so naming the Nutri-Score is also the accurate wording. A comment above the key in every file,
  the English and each translation, says so, so that nobody rewords it towards "health" without checking with the
  partners first.
- No Lithuanian or Estonian files: they fall back to English until the partners deliver translations.

### `Labels` Moves to a Package of Its Own

`Labels` sits in `eu.tealhelix.howibuy.services.v1.basket` because the basket was its first user. It moves to
`eu.tealhelix.howibuy.services.v1.labels`, together with its bundles (`BadgeLabels`, `BasketMatchLabels`), `LabelsTest`
and the test bundles (`BadgeLabels_xx`, `IncompleteLabels`, `IncompleteLabels_el`), so that all the wording HowiBuy
shows its users sits in one directory. Its callers are `BasketAssessmentServiceImpl` and `DashboardServiceImpl`. The
javadoc's rule "one bundle per enum (`<Enum>Labels`)" becomes "one bundle per set of labels": `ExplanationLabels`
labels `ScoredSustainabilityDimension` in one role, and plain names of the dimensions would be
`ScoredSustainabilityDimensionLabels`.

### The Feedback Key

The key keeps its 110 bytes and 147 characters. Byte 89, the Substitutability until now, holds two nibbles:

| Bits | Content                                                                                        |
|------|------------------------------------------------------------------------------------------------|
| 7–4  | The Substitutability, 5, 4 or 3                                                                |
| 3–0  | The Most Improved Dimension: 1 `ENVIRONMENT`, 2 `ANIMAL_WELFARE`, 3 `SOCIO_ECONOMIC`, 4 `HEALTH` |

- Format version 1 changes in place: spec 007 is unreleased (its commits are on no tag), and every key expires within a
  day anyway.
- Nibbles, so that a hex dump stays readable: `0x52` is Substitutability 5, `ANIMAL_WELFARE`.
- The codes are fixed here and mapped in `FeedbackKeyService`, never taken from `ordinal()`, so that reordering the
  enum cannot change what a key decodes to. Code 0 is unused, so a forgotten field never decodes to a dimension.
- Issuing refuses a Substitutability that does not fit a nibble (outside 0–15) with an `IllegalArgumentException`, as
  it refuses a score outside [0, 1].
- Opening decodes the dimension after the signature verifies. An unknown code under a valid signature can come only
  from our own bug, so it throws `IllegalStateException` (a server error), not `400`.
- `AlternativeOffer` gains `ScoredSustainabilityDimension getMostImprovedDimension()`.
  `ProductAssessmentServiceImpl.withListedProduct` takes it from the Alternative.
- Spec 007's layout table, `FeedbackKeyService`'s javadoc and the glossary's **Feedback Key** follow.

### Persistence

`TH_FEEDBACK_ON_ALTERNATIVE` gains `most_improved_dimension` (`VARCHAR(20)`, not null,
`NL_TH_FEEDBACK_ON_ALTERNATIVE__MOST_IMPROVED_DIMENSION`), after `substitutability`. It is folded into the changeset
that creates the table, `20261117_feedback_on_alternative.xml`, which is unreleased. `FeedbackOnAlternativeEntity` maps
it `@Enumerated(STRING)`, as `vote`, and the DAO stores it from the offer. Only the dimension is stored, not the
sentence: the wording may change, and the request's language is not in the key.

### Glossary

`CONTEXT.md` gains:

- **Most Improved Dimension**: the Scored Sustainability Dimension whose Normalised Score an Alternative raises most
  over the Reference Product's. Of equal rises, the one the user's personal Weighting Profile weighs more, then the
  first by name. _Avoid_: main benefit, biggest impact, key dimension.
- **Explanation**: the sentence that names an Alternative's Most Improved Dimension to the user, in their language.
  _Avoid_: reason, justification, rationale, description.

The entry for **Alternative** says that it names its Most Improved Dimension.

## Testing Decisions

- `ScoredProductTest` (new, `sustainability-scoring`), plain JUnit with stated Normalised Scores. Fixtures use values
  that are exact in binary (0.25, 0.5, 0.75), since decimal ones such as 0.3 − 0.1 and 0.5 − 0.3 differ in their last
  bit:
  - the largest rise wins (the table of the request: `ANIMAL_WELFARE` at +0.5);
  - a dimension that falls does not get in the way of the one that rises most;
  - equal rises go to the dimension of the larger personal weight;
  - equal rises and equal weights go to the first name: `ANIMAL_WELFARE` over `ENVIRONMENT`, which declaration order
    would get wrong;
  - under the scientific profile, equal rises go by name.
- `SubstitutionSearchTest`: each Alternative carries the dimension its product improves most over the Reference
  Product. The existing tests keep passing unchanged, which shows the draws did not move.
- `ScoredArchetypesTest`: the Alternative carries the dimension and its sentence in English, in Greek, and in English
  for a language without a file.
- `LabelsTest`: every `ScoredSustainabilityDimension` has an Explanation in English and in Greek, with no fallback
  warning.
- `FeedbackKeyServiceTest`:
  - each of the four dimensions survives issue and open, with each Substitutability;
  - byte 89 of a decoded key is `0x52` for Substitutability 5 and `ANIMAL_WELFARE`;
  - a Substitutability of 16 is refused at issue;
  - a key with dimension code 0 or 5, re-signed in the test with the test secret, throws `IllegalStateException` when
    opened.
- `FeedbackOnAlternativeDaoImplTest`: the dimension is stored in its column, read back with JDBC as the other columns
  are (the DAO finds only the vote and the comment).
- `FeedbackOnAlternativeServiceImplTest`: the stored offer carries the dimension of the key.
- `ProductAssessmentServiceImplTest`: the Feedback Key opens to the Alternative's dimension.
- `ProductAssessmentTest` (`@QuarkusTest`): an Alternative carries `mostImprovedDimension` and an `explanation` in the
  language of the request (`el` gives the Greek sentence); a vote stores the dimension.
- `OpenApiContractTest`: `mostImprovedDimension` refers to `ScoredSustainabilityDimension`, and `explanation` is a
  string.

## Steps

Stop after each step for review and commit.

1. **Refactoring:** `Labels` and its bundles move to `services.v1.labels`, and its javadoc is relaxed.
2. **The Most Improved Dimension and the Explanation:**
   - `ScoredProduct.mostImprovedDimensionOver`, the engine's `Alternative`, `SubstitutionSearch`;
   - `ExplanationLabels` (English and Greek) and `Labels.EXPLANATIONS`;
   - the language through `SingleProductAssessor` to `ScoredArchetypes`, and both fields on `AlternativeForProduct`;
   - `openapi.yaml`, `OpenApiContractTest`, `ProductAssessmentTest`;
   - the glossary terms.
3. **The dimension in the Feedback Key:**
   - the packed byte and `AlternativeOffer`;
   - the column, the entity, the DAO;
   - spec 007's layout table, `FeedbackKeyService`'s javadoc, and the glossary's **Feedback Key**.

## Out of Scope

- Explaining Good Enough or No Alternative.
- Numbers in the sentence ("+0.5 in animal welfare"), or more than one dimension per Alternative.
- Wording that depends on the user's own weights, or explaining why the draw picked this Alternative over the others
  of its Pool.
- Lithuanian and Estonian sentences, which are the partners' to supply.

## Further Notes

- The partners should check the HEALTH sentence, in every language, against Regulation 1924/2006 before it reaches
  shoppers. We are not lawyers, and whether a retailer's app showing our text counts as a "commercial communication"
  under the Regulation is for someone who is.
- Editing the changeset that creates `TH_FEEDBACK_ON_ALTERNATIVE` changes its checksum. A development database that
  has already applied it needs the table dropped and its `DATABASECHANGELOG` row deleted (or a fresh database) before
  Liquibase runs again.
