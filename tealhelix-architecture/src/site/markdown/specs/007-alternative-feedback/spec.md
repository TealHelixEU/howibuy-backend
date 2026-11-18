# Feedback on Alternatives

Status: draft

Domain vocabulary follows the project glossary (`tealhelix-architecture/src/site/markdown/CONTEXT.md`, section
"Product Sustainability Assessment").

## Problem Statement

As a retailer's customer, I want to say whether an Alternative HowiBuy offered me is relevant and fits my
sustainability priorities. As a researcher, I want those votes kept with everything that led to the Alternative, so
that a bad match can be told from a draw the user simply disagrees with. Today the product assessment keeps nothing, so
a vote has nothing to refer to.

## Solution

Each Alternative of a product assessment carries a **Feedback Key**: an opaque string, signed by HowiBuy, that has an
id of its own and names what was offered (the scanned product, its archetype, the Alternative's archetype and product,
the compass Attempt in force, the scores, the Substitutability), when, and, through the signature only, to whom and in
which Catalogue. The retailer shows 👍/👎 next to the Alternative and, when the user votes, sends the key back with the
vote and an optional comment. HowiBuy checks the signature and the key's age and stores the vote with the content of the
key. The assessment itself still stores nothing.

Only Alternatives are rated. A key holds one vote: the latest request with it wins, vote and comment together, so a
retried request or a corrected misclick does not count twice. Every assessment hands out new keys, so the votes a user
gives the same Alternative on different assessments are all kept. Nobody reads the votes through the API; they leave the
database as exports, on request.

## User Stories

1. As a retailer's customer, I want to mark an Alternative 👍 Useful or 👎 Not useful, and optionally say why.
2. As a retailer's customer, I want to change my vote or add a comment to it.
3. As a retailer, I want to send a vote with nothing to keep but the string HowiBuy handed me with the Alternative, and
   to retry a request without the vote counting twice.
4. As a researcher, I want each vote stored with the products, archetypes, scores, Substitutability and compass Attempt
   of the Alternative as offered, and with when it was offered, first voted on and last changed.
5. As a researcher, I want the votes of every assessment, not only the latest of each user, to study how opinions
   change over time.
6. As an operator, I want only votes on Alternatives HowiBuy actually offered to that user to count, and only for a
   limited time after the offer.

## Implementation Decisions

### API (version 0.5.0)

`AlternativeForProduct` (`howibuy-model`) gains `@Nullable String getFeedbackKey()`: set whenever the Alternative has a
product (`getProduct()`), `null` otherwise. The outcome itself carries no key.

The vote is a new method of `ProductAssessmentResource`, under the same tag:

```
POST /api/howibuy/v1/assessment/product/feedback
  Token: impersonation token (user + Catalogue), as the product assessment
  Body:  FeedbackOnAlternativeRequest { feedbackKey, vote, comment? }
  → 204; the vote stored
```

- `vote`: new enum `FeedbackVote { USEFUL, NOT_USEFUL }` in `eu.tealhelix.howibuy.v1.types`. An enum rather than a
  boolean, so that another answer can join without changing the type.
- `comment`: optional, at most 1000 characters, counted in UTF-16 code units as JavaScript's `String.length` counts
  them (`BadInputValueException.throwForStringMaxLength`). Blank counts as none.
- `400`: the body is missing or unreadable, `feedbackKey` or `vote` is missing, the comment is too long, the key is
  malformed (not base64url, wrong length, unknown version), or the key has expired.
- `403`: the token names no Catalogue or belongs to a service account (as the assessment), or the key's signature does
  not verify for this user and Catalogue. A forged key and a key issued to another user cannot be told apart, and both
  get `403`.
- A token-less request gets what the other assessment endpoints get; the pending 401-vs-403 fix covers this endpoint too.
- **The latest request with a key wins, vote and comment together.** A request without a comment removes the one an
  earlier request with the same key left, so the retailer sends the comment with every request for the key. A repeat
  that changes nothing changes nothing, and is answered `204` like any other. The OpenAPI description says so.

### The Feedback Key

A fixed-width binary record, then a truncated HMAC, encoded as base64url without padding: 110 bytes, 147 characters.

| Offset | Bytes | Content                                                                            |
|--------|-------|------------------------------------------------------------------------------------|
| 0      | 1     | Format version, `1`                                                                |
| 1      | 4     | The key's own id, a random 32-bit number                                           |
| 5      | 16    | The scanned product's retailer product id                                          |
| 21     | 16    | The Reference Product's archetype id                                               |
| 37     | 16    | The Alternative's archetype id                                                     |
| 53     | 16    | The Alternative's retailer product id                                              |
| 69     | 16    | The compass Attempt the personal Weighting Profile came from; all zeros if none    |
| 85     | 4     | When the assessment was made, epoch seconds, unsigned                              |
| 89     | 1     | The Substitutability (bits 7–4) and the Most Improved Dimension (bits 3–0)         |
| 90     | 2     | The Reference Product's scientific Overall Score, `round(score × 65535)`, unsigned |
| 92     | 2     | The Alternative's scientific Overall Score, the same way                           |
| 94     | 16    | HMAC-SHA256, its first 16 bytes                                                    |

- The key id is drawn anew for every key, even for two keys of the same offer. It is not unique on its own: a vote is
  identified by the user, the scanned product, the Alternative's product and the key id together (see Persistence),
  and that identity is what makes a repeated request "the same vote". Two keys of one user for the same pair of
  products share an id with a chance of 1 in 2³², and the later vote then replaces the earlier one.
- The time is unsigned, good until 2106.
- Byte 89 holds two nibbles, so that a hex dump stays readable: the Substitutability, 5, 4 or 3, and the code of the
  Most Improved Dimension (spec 008): 1 `ENVIRONMENT`, 2 `ANIMAL_WELFARE`, 3 `SOCIO_ECONOMIC`, 4 `HEALTH`. `0x52` is
  Substitutability 5, `ANIMAL_WELFARE`. The codes are fixed here, never taken from `ordinal()`, and 0 is unused, so
  that a field left out never decodes to a dimension. Issuing refuses a Substitutability outside 0–15.
- The scores are fixed point: decoded as `n / 65535`, each is within 0.00001 of the assessment's. One byte would be too
  coarse: an Alternative a little better than its Reference Product could decode to the same score. A score outside
  [0, 1] is a bug, and issuing a key throws rather than clamping it.
- The HMAC covers bytes 0–93, then the user id and the Catalogue id as UTF-8, each followed by a zero byte. The user
  and the Catalogue are those of the assessment's token, and they are checked against the vote's token. Neither
  appears in the key.
- Our own UUIDs, never the Retailer's product keys, which have no fixed length.
- The key is signed, not encrypted: the retailer can decode our ids. That's harmless, because it already sees our user
  id in the impersonation token.
- Opening a key checks, in this order: the shape (`400`), the signature, compared in constant time
  (`MessageDigest.isEqual`, `403`), the code of the Most Improved Dimension, the age (`400`). A key is expired when more
  than the configured validity has passed since the assessment. An unknown code under a valid signature can come only
  from a bug of HowiBuy, so it throws `IllegalStateException` (`500`).
- Not a JWS. A JWS signed like our access tokens would look like one, and it would be several times as long.
- `AlternativeOffer`, the record a key encodes, is named after the thing and lives in `howibuy-services-model` (it
  reaches the DAO). `FeedbackKeyService` (`howibuy-services`, an internal bean) has `issue(UserId, CatalogueId,
  AlternativeOffer) → String` and `open(UserId, CatalogueId, String) → FeedbackKeyContent`, the key id and the offer.
  `FeedbackKeyContent` lives in `howibuy-services-model` too, since the DAO finds a vote by it. The offer's time is an
  `Instant`, taken from `DateTimeService.currentTimeMillis()` like the age of a key, so expiry can be tested and no time
  zone is involved.

### Issuing the Keys

`ProductAssessmentServiceImpl` signs a key for each Alternative that has a product, once the products are known
(`withListedProducts`). It needs ids that today's types don't carry:

- `ProductIdentification.Identified` gains the scanned product's `RetailerProductId`.
- `CatalogueAssortmentService.listedProducts` hands over the retailer product id beside each `ListedProduct`. The id
  stays out of `ListedProduct`, which is serialized.
- The attempt id of `PersonalWeightsProvider.forUser` is kept, not mapped away.
- The scores, the Substitutability and the Most Improved Dimension are those already on the outcome and the
  Alternative.

One assessment has a single assessment time, which every key of a batch shares.

### Recording a Vote

New `FeedbackOnAlternativeService` (`howibuy-service-interfaces`) with `recordFeedback(User, CatalogueId, String
feedbackKey, FeedbackVote, @Nullable String comment) → Uni<Void>`, implemented in `howibuy-services`:

- `requirePerson`, then the inputs (`RequiredInputMissingException`, `BadInputValueException`), then
  `FeedbackKeyService.open`.
- Looks for the user's vote with the key's identity (the two retailer product ids and the key id):
  - **none:** looks up the product keys of both retailer products (one query) and stores the vote beside the ids, with
    `recorded_at` from `DateTimeService`. Products leave HowiBuy when the retailer's feed removes them, and from then on
    an id alone names nothing. A product removed between the assessment and the vote leaves its key `null`; the vote
    still counts.
  - **one with the same vote and comment:** nothing.
  - **one that differs:** replaces its vote and comment and sets `changed_at`.
- JPA throughout, no native SQL. The DAO has plain data methods (find by the vote's identity, persist, change the
  vote); the service decides between them. In `howibuy-services-model`, `Feedback` is the vote and the comment, which
  the DAO finds and changes, and `FeedbackOnAlternative` the first vote with everything stored beside it.
- Two first requests with the same key can race, for instance on a double click. The loser's insert breaks the unique
  identity and the DAO answers `EntityAlreadyExistsException`. After its failed transaction, the service finds the
  winner's row by the same identity, user included, and applies the loser's request to it, as
  `UserServiceImpl.findOrCreateUserFromValidIdmId` does, so the latest request still wins. Hibernate logs the lost
  insert as a WARN (`SQLState: 23505`), the same accepted noise as the profile race.
- The log line names the user and the key's ids, never the comment.

### Persistence

New changelog `changelogs/v1.0.0/20261117_feedback_on_alternative.xml` in `howibuy-dao-hibernate-reactive`, included by
`howibuy.db.changelog.xml`. `TIMESTAMP` / `LocalDateTime` in the server's zone, as everywhere else.

`TH_FEEDBACK_ON_ALTERNATIVE`, one row per Feedback Key that was voted with:

- `id` (PK), `user_profile_id` (FK to `TH_USER_PROFILE`), `catalogue_id` (FK to `TH_CATALOGUE`), `feedback_key_id`
  (`INTEGER`);
- `scanned_retailer_product_id`, `scanned_product_key` (nullable), `reference_archetype_product_id`;
- `alternative_retailer_product_id`, `alternative_product_key` (nullable), `alternative_archetype_product_id`;
- `substitutability` (`SMALLINT`), `most_improved_dimension` (`VARCHAR(20)`), `reference_overall_score`,
  `alternative_overall_score` (`DOUBLE PRECISION`, the decoded scores);
- `compass_attempt_id` (nullable);
- `assessed_at`, `recorded_at` (the first vote), `changed_at` (the latest change, nullable);
- `vote` (`VARCHAR`), `comment` (`VARCHAR(1000)`, nullable).

The vote's identity is unique: (`user_profile_id`, `scanned_retailer_product_id`, `alternative_retailer_product_id`,
`feedback_key_id`), constraint `UQ_TH_FEEDBACK_ON_ALTERNATIVE__USER_SCANNED_ALTERNATIVE_KEY_ID`: the full list of
columns would pass PostgreSQL's 63 characters. The key id alone is not, and nothing may treat it as an identifier. The
archetypes, the Attempt and the time stay out of the identity: within one user and one pair of products they would
lower an already negligible chance of a collision.

No FK to the retailer products or the archetypes, as with `TH_PURCHASED_BASKET_PRODUCT`: the Catalogue Sync deletes
retailer products. No FK to the compass Attempt either, since the SFC is another bounded context. A
`FeedbackOnAlternativeDao`: `findFeedback` by the identity, `store`, `changeFeedback`. Nothing reads the votes
otherwise. The product keys come from a new `RetailerProductDao.findProductKeys`, which leaves out the products that no
longer exist.

### Configuration

- `config.feedback.keySecret`: base64url, at least 32 bytes once decoded; HowiBuy fails at startup otherwise (the bean
  observes `@Initialized(ApplicationScoped.class)`, so it is created as the application starts). A secret of its own,
  never `config.jwt.secret`. **Empty in `application.properties`**, so a deployment must set it through the
  environment (`CONFIG_FEEDBACK_KEYSECRET`); development and test values under `%dev.` and `%test.`.
  `catalogue-sync-e2e` passes one to the HowiBuy process (`DeployableProcess` config).
- `config.feedback.keyValidityInSeconds`: default `86400` (24 hours). It is read when a key is opened, so a change
  applies to keys already issued.

## Testing Decisions

- `FeedbackKeyService`, plain JUnit with a fixed clock:
  - every field survives issue and open, with and without an Attempt, the scores within 0.00001;
  - scores of 0 and 1 survive exactly; a score below 0 or above 1 is refused at issue;
  - an assessment time after 2038 survives (the time is unsigned);
  - the key is 147 characters of the base64url alphabet;
  - two keys issued for the same offer have different ids;
  - every byte flipped is refused (`403`);
  - another user and another Catalogue are refused (`403`);
  - expiry exactly at the validity and one second past it;
  - malformed input (`400`): not base64url, too short, too long, unknown version.
- Assessment: each Alternative with a product carries a key that opens, for the assessing user and Catalogue, to the
  expected ids, Attempt, scores and Substitutability. An Alternative without a product has none. A batch's keys share
  one assessment time.
- `FeedbackOnAlternativeServiceImpl`: Mockito, as `BasketAssessmentServiceImplTest`, the DAOs mocked and a real
  `FeedbackKeyService` issuing and opening the keys.
  - The stored fields come from the key and the lookup.
  - A blank comment becomes `null`; 1000 characters pass and 1001 fail.
  - A missing key or vote; a service account; a key of another Catalogue.
  - A removed product gives a `null` key.
  - For an existing vote: the same vote and comment change nothing; another vote, another comment, or no comment
    replaces both and sets `changed_at`.
  - A lost race is applied to the winner's row.
- DAO, through JPA: a vote persisted, found by its identity and changed; a second insert with the same identity is
  refused; the same key id with another user or another pair of products is a vote of its own.
- `@QuarkusTest` (`ProductAssessmentTest`, beside the other methods of the resource), real DB, the tokens decoded by
  the stubbed `TokenHelper` of the other assessment tests:
  - assess, vote on an Alternative with its key, and read the row back;
  - the same request twice gives one unchanged row;
  - the opposite vote with the same key overwrites it;
  - keys of two assessments give two rows;
  - a key used with another user's token gets `403`, as does a token without a Catalogue, such as a handoff token;
  - each malformed request gets `400`, naming its input.
- `OpenApiContractTest`: the new path, its request schema, whose votes are those of `FeedbackVote`, and `feedbackKey`
  on the Alternative.

## Steps

Stop after each step for review and commit.

1. **The key on each Alternative:**
   - the configuration;
   - `AlternativeOffer` and `FeedbackKeyService`;
   - the ids carried through the assessment;
   - `feedbackKey` on `AlternativeForProduct`;
   - API 0.5.0, `openapi.yaml`, `OpenApiContractTest`;
   - the secret passed by `catalogue-sync-e2e`.
2. **Recording a vote:**
   - the changelog, the entity, the DAO;
   - `FeedbackVote`, `FeedbackOnAlternativeService`;
   - the resource method and its request;
   - the OpenAPI;
   - the glossary terms **Feedback** and **Feedback Key** in `CONTEXT.md`.

## Out of Scope

- Votes on the Recommendation as a whole: Good Enough, No Alternative.
- Reading the votes through the API, aggregating them, or showing a user's earlier vote in the assessment answer.
- Letting the votes change what is offered (adaptive feedback).
- Limiting the rate of votes. A retailer can still collect a key per assessment and vote with each.
- Keeping each change of a vote within one key: only the latest stands.
- XP or badges for voting.

## Further Notes

- The buttons are the retailer's to build, since only the retailer shows Alternatives, and they are optional: a retailer
  that never calls the endpoint loses nothing else.
- The comment is free text and may hold personal data. It is stored with the user id, and the API cannot yet delete a
  customer's data or revoke a consent.
- The longest useful wait may be the user trying the Alternative at home. With a 24-hour validity, that vote reaches
  HowiBuy only if the retailer shows the buttons again on a later assessment, which offers the same Alternative with a
  fresh key.
