# TealHelix — Domain glossary

The ubiquitous language for the TealHelix project, grouped by bounded context. This file is a
glossary and nothing else — no implementation details.

## Sustainable Food Compass (SFC)

The bounded context for a multilingual questionnaire that captures a user's attitudes across the
facets of food sustainability. Its per-user results feed HowiBuy product assessment.

**Sustainable Food Compass (SFC)**:
The questionnaire as a whole — the fixed set of categories and questions a user works through.
_Avoid_: survey, quiz, poll

**Sustainability Dimension**:
One of the five fixed facets of food sustainability a user is asked about: Ecological, Social,
Economic, Health, Animal welfare. A closed, fixed set. Not to be confused with the four Scored
Sustainability Dimensions that product assessment measures — see that entry for the mapping.
_Avoid_: axis, pillar, aspect

**Category**:
A themed grouping of questions that a user works through together. Each category addresses exactly
one sustainability dimension (today one category per dimension, though a dimension may hold several)
and carries its own localized name, rich description, and links (a video link and a link to a
detailed description). Questions belong to a category.
_Avoid_: section, topic, group

**Question**:
A single text prompt the user answers by picking one option from the fixed scale shared by every
question. Belongs to one category and has a fixed position within that category. Its text is
localized.
_Avoid_: item, prompt

**Scale Option**:
One of the five fixed, ordered points (1–5) on the Likert scale shared by every question, carrying a
localized label. The same five options apply to all questions.
_Avoid_: choice, rating

**Attempt**:
One round of the compass by one user — the container for that user's answers to every question. A
user works through at most one in-progress attempt at a time (pause and resume freely); completing
it validates that every question is answered, then freezes it as an immutable historical record and
begins a stability window before a new, blank attempt may be started.
_Avoid_: submission, session, response, try

**Answer**:
A user's selected scale option for a specific question within an attempt. Its presence marks the
question answered in that attempt; its absence marks it unanswered. Language-independent (an ordinal
1–5).
_Avoid_: reply

**Frontier**:
The question a user is guided to next within a category — the first one, in position order, they have
not answered. Being defined by the answers rather than by where the user has been, it stays at the
earliest unanswered question even after an earlier answer is revised, and a fully answered category
has none. Its mirror, the question a user steps back to, is the last one they have answered.
_Avoid_: current question, cursor, position

**Stability Window**:
The configured period after an attempt is completed during which no new attempt may begin, so the
completed answers stay stable for the external scientific model that consumes them.
_Avoid_: lock period, cooldown

## Product Sustainability Assessment

The bounded context that answers, for a product a user has scanned, how sustainable it is and what
better thing they could buy instead. It reads the user's compass results but owns none of them.

**SAFAD Taxonomy**:
The fixed three-level classification of foods the assessment is built on: twenty broad Level 1
categories, subdividing into Level 2, subdividing into Level 3. Every Archetype Product hangs off a
Level 3 category. Level 2 is the level at which Substitutability is expressed.
_Avoid_: food tree, product hierarchy, classification, L1/L2/L3 as standalone nouns

**Archetype Product**:
A representative food, standing for every real product of its kind, carrying the measured indicator
values the assessment scores. A scanned product is assessed by matching it to an archetype; it is
never scored directly. Leaf of the SAFAD Taxonomy.
_Avoid_: reference food, generic product, proxy, template

**Reference Product**:
The Archetype Product the scanned product was matched to — the thing an Alternative is offered
against, and the baseline any improvement is measured from. A role, not a kind: any archetype is the
reference product of the assessment that matched it.
_Avoid_: original, source product, input product

**Scored Sustainability Dimension**:
One of four facets an Archetype Product is measured and scored on: Environment, Animal Welfare,
Socio-economic, Health. Deliberately **not** the compass's five Sustainability Dimensions:
Socio-economic covers the compass's Social and Economic together, because the product data's social
indicators include economic ones, such as a fair wage; and Ecological (compass) and Environment
(here) name the same facet under two names. The two sets are distinct types and must never share
one enum without an explicit mapping.
_Avoid_: sustainability dimension (unqualified — that is the compass's term), axis, pillar, aspect,
criterion, Social (for Socio-economic); and never write "the five dimensions" in this context

**Indicator**:
One measured quantity of an Archetype Product contributing to a single Scored Sustainability
Dimension — an environmental impact category, an animal welfare index, a socio-economic indicator.
Health has none: it is derived from the product's Nutri-Score Points.
_Avoid_: metric, factor, variable, impact (bare)

**Nutri-Score Points**:
The number behind an Archetype Product's Nutri-Score letter, lower being healthier, from which its
Health is derived. Some Archetype Products, such as infant food, have **no Nutri-Score**, and so no
points: they have no Normalised Scores and no Overall Score, and the
assessment says nothing about them.
_Avoid_: FNS score, nutrition score, health points, Nutri-Score (bare, for the number — that is the
letter)

**Single Score**:
One Scored Sustainability Dimension of one Archetype Product reduced to a single number, by
weighting its Indicators and summing; Health's is the Nutri-Score Points. Expressed in the
dimension's own units and direction, so scores of different dimensions are not comparable and a
higher one is not necessarily better.
_Avoid_: raw score, aggregate, subtotal, sum

**Normalised Score**:
A Single Score rescaled between 0 and 1 so that the four dimensions become comparable, and
inverted so that higher always means more sustainable. The scale runs between the 1st and the 99th
percentile of the corpus, every Archetype Product that has a Nutri-Score, and a score beyond either
end is held at it; Animal Welfare and Socio-economic, whose Single Scores are heavily skewed, are
compressed logarithmically first. Only ever meaningful relative to that corpus.
_Avoid_: scaled score, index, percentage, rating

**Weighting Profile**:
The four weights, one per Scored Sustainability Dimension, that reduce a product's four Normalised
Scores to one Overall Score. Two exist: the **scientific** profile, which weighs the four equally
and is the same for everyone; and the **personal** profile, derived from a user's completed compass
Attempt — how important they said each Sustainability Dimension is, the lowest Scale Option
weighing nothing, with Social and Economic averaged into Socio-economic. A user without a completed
Attempt is given the scientific profile in place of a personal one.
_Avoid_: weights (bare), preference vector, user profile, settings

**Overall Score**:
An Archetype Product's four Normalised Scores combined under one Weighting Profile — the single
number, between 0 and 1, by which products are compared. A product has one per profile, so "the
overall score" is never said without naming the profile. The scientific one decides what counts as
better; the personal one only which of the better products is offered.
_Avoid_: final score, total, sustainability score

**Substitutability**:
The directional judgement that one Level 2 category's foods may stand in for another's on the
plate, graded by a degree: the higher the degree, the more readily. Established by WP3 and fixed;
not derived from the scores, and not a statement that the substitute is better.
_Avoid_: similarity, compatibility, interchangeability, swappability

**Recommendation**:
The assessment's answer to "is there something better to buy?", one of four. **Recommended**:
Alternatives are offered. **Good Enough**: the Reference Product passes the Gate, so none is sought.
**No Alternative**: every Pool is empty. **No Score**: the Reference Product has no Nutri-Score, so
nothing is said.
_Avoid_: suggestion, advice, verdict, result; "good choice" for No Alternative (nothing better being
stocked does not make a product good)

**Gate**:
The scientific Overall Score, fixed by WP3, at or above which a Reference Product is Good Enough:
no Alternative is sought for it, whatever the user's weights.
_Avoid_: threshold (bare), cut-off, pass mark

**Pool**:
The Archetype Products an Alternative is drawn from, one Pool for each of the degrees of
Substitutability 5, 4 and 3: those some active Listing of the user's Catalogue is classified as,
whose category is substitutable for the Reference Product's at exactly that degree, and whose
scientific Overall Score is strictly higher than the Reference Product's. The Reference Product
itself is never in one.
_Avoid_: shortlist, options

**Alternative**:
A Retailer Product, from an active Listing in the user's Catalogue, offered in place of the scanned
product. It stands for an Archetype Product drawn at random from a Pool, the draw favouring a
higher personal Overall Score; the same user scanning the same product is offered the same one, as
long as that Pool and their Weighting Profile stay the same. One is offered from each Pool that is
not empty, so up to three per assessment, the closest degree of Substitutability first. How much
better it is is always told on the scientific Overall Score, the only one guaranteed to improve.
Each names its Most Improved Dimension, and tells the user in an Explanation.
_Avoid_: substitute, suggestion, recommendation (that is the answer as a whole), swap, replacement

**Most Improved Dimension**:
The Scored Sustainability Dimension whose Normalised Score an Alternative raises most over the
Reference Product's, the rises weighed by no profile. Of equal rises, the one the user's personal
Weighting Profile weighs more, then the first by name. Always a rise: an Alternative's scientific
Overall Score is strictly higher.
_Avoid_: main benefit, biggest impact, key dimension

**Explanation**:
The sentence that names an Alternative's Most Improved Dimension to the user, in their language,
English where there is no translation. Comparative, never superlative: it says what improves on the
scanned product, not what is best.
_Avoid_: reason, justification, rationale, description

**Feedback**:
A user's vote on an Alternative they were offered, Useful or Not useful, with what they said of it,
if anything. It is given with the Alternative's Feedback Key, and a user has one Feedback per key:
the latest they gave with it. Kept with the offer the key names, for research; never read back
through the API.
_Avoid_: rating, review, like

**Feedback Key**:
The opaque string, signed by HowiBuy, that each Alternative with a product carries. It names what
was offered, its Most Improved Dimension, and when; its signature binds it to the user and the
Catalogue of the assessment. Every assessment issues new ones, and each is accepted for a limited
time after the assessment.
_Avoid_: token (that is what authenticates a request), ticket (that opens a handoff session)

## Basket Assessment

The part of HowiBuy that judges a user's basket as a whole rather than product by product, and rewards the user for
the baskets they actually buy. It builds on the Product Sustainability Assessment for identifying and scoring each
product.

**Basket**:
The set of distinct products a user is about to buy or has bought in one go, named by the Retailer's product keys.
How many of each product is not part of it. Only the products that have an Overall Score count towards how the Basket
is judged and what it earns.
_Avoid_: cart, order, shopping list

**Purchased Basket**:
A Basket the Retailer has registered as actually bought. Only a Purchased Basket is kept, earns XP and Badges, and
moves the Streak.
_Avoid_: order, transaction, receipt

**Basket Match**:
How well a Basket matches the user's own priorities: Excellent, Good or Needs improvement, from the average of its
products' personal Overall Scores. It is the only judgement of a Basket made on the personal Overall Score; how
sustainable the Basket is, for XP, the Streak and the Problematic Products, is decided on the scientific one. A Basket
none of whose products has an Overall Score has no Basket Match.
_Avoid_: basket grade, basket score, basket rating

**Problematic Product**:
A product of a Basket whose scientific Overall Score is 0.8 or less. Problematic Products are reported lowest
scientific Overall Score first.
_Avoid_: bad product, issue

**XP (Experience Points)**:
The points a user earns for the Purchased Baskets they buy, on the scientific Overall Scores of each Basket's
products: for every product above 0.8, and a bonus for the Basket as a whole when it has enough products with an
Overall Score and their average is high enough. A user has a running total of XP.
_Avoid_: points (bare), score, credits

**Streak**:
The number of a user's Purchased Baskets in a row, in the order they were registered rather than bought, each with a
product whose scientific Overall Score is above 0.8. A Purchased Basket whose products with an Overall Score are all at
0.8 or less resets it to 0; one with no product that has an Overall Score leaves it as it is.
_Avoid_: run, combo, chain

**Badge**:
An award a user earns once and keeps, identified by a code. Each level of a series is a Badge of its own, such as
Environmental Hero Level 1. What awards a Badge is a rule kept apart from it, which may change without taking an
earned Badge away. Today every Badge is awarded for a number of purchased products whose Normalised Score of one
Scored Sustainability Dimension is above 0.8, each product counting once per Purchased Basket.
_Avoid_: achievement, trophy, medal, reward

## Retailer Catalogue

The bounded context that receives partner Retailers' product data, keeps it current, and has every
product classified ahead of time, so that assessment looks a scanned product up instead of
interpreting it.

**Retailer**:
A partner company whose products HowiBuy assesses, such as Rimi or Kritis. One Retailer may sell in
several countries, through one Catalogue per country.
_Avoid_: partner, chain, client, shop

**Catalogue**:
One of a Retailer's e-shops, serving one country with its own assortment and prices. Every
assessment happens within exactly one Catalogue. Each Catalogue has a **Primary Language**: every
product it lists is named in it, and names fall back to it.
_Avoid_: e-shop, store, market, country (as the name of this concept)

**Retailer Product**:
A physical product as the Retailer identifies it, by the Retailer's own product id. The same id in
two Catalogues is the same Retailer Product. Different ids are different Retailer Products, even
for physically identical goods. It has a name per language, and characteristics and tags that are
the same in every language.
_Avoid_: SKU, item, article

**Listing**:
A Retailer Product on sale in one Catalogue, at that Catalogue's price. A product sold in only one
country has one Listing.
_Avoid_: offer, availability, stock entry

**Inactive**:
A Listing that is missing from its Catalogue's latest Snapshot Feed or was named in a Deletion Feed.
It is never offered as an Alternative, but it is still assessed when scanned, and it keeps its
Classification so that it can come back without being classified again.
_Avoid_: deleted, discontinued, out of stock

**Last Seen**:
When a Listing last appeared in a Feed. An Inactive Listing not seen for long enough is removed for
good.
_Avoid_: last updated, last modified

**Feed**:
The product data a Retailer sends for one Catalogue, or for all its active Catalogues in one file.
A **Snapshot** Feed is the complete current assortment, so a Listing missing from it becomes
Inactive. A **Delta** Feed carries only what changed, so a missing Listing means nothing. A
**Deletion** Feed explicitly names Listings to make Inactive.
_Avoid_: import, upload, export, file, dump

**Ingestion Run**:
The processing of one Feed for one Catalogue, from its receipt to the Retailer Products and
Listings it changes, with its outcome and counts. A Feed for several Catalogues has one Ingestion
Run per Catalogue.
_Avoid_: import job, batch, sync, load

**Product Change**:
The complete current state of a Retailer Product and its Listings, or the fact that it was
removed, as read in order from Ingestion's change cursor. A product changed several times between
two reads appears once. Unchanged products produce none.
_Avoid_: event, message, delta, update

**Catalogue Sync**:
The operator command that carries Product Changes from Ingestion into HowiBuy. It never
classifies.
_Avoid_: import, replication, classification run

**Classification**:
The match of a Retailer Product to an Archetype Product, made ahead of time by any Classifier. A
Retailer Product has at most one Classification, whatever languages it is named in. It may conclude
that no archetype matches.
_Avoid_: recognition, identification, categorisation, assessment (that is the request-time step)

**Classification Attempt**:
One classifier's match of a Retailer Product, made from the product's name in one language. The
product's Classification is resolved from its attempts, and attempts that disagree are flagged
for review and resolved by the Retailer's classification language. Each attempt records its
classifier and classifier version; there is no other record of a classification run.
_Avoid_: try, guess, run

**Classifier**:
Who made a Classification Attempt, one of three, in order of precedence. **Manual**: one of us,
such as an operator correcting a Classification or settling one flagged for review. **Expert**: a
domain source we trust but do not run, such as WP3. **LLM**: the language model HowiBuy runs. A
higher one's attempts outweigh a lower one's.
_Avoid_: source, WP3 (for the classifier), person (an expert is one too)
