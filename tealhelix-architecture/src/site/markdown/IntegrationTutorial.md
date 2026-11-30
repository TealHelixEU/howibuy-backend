# Integration tutorial

This tutorial takes a Retailer through its integration with HowiBuy, on a local stack built from this repository. The
Retailer is Lime Fresh, a made-up Greek supermarket that the development database seeds. It sells 25 made-up products,
modelled on real ones and named in Greek and English. After the local stack is up:

- Lime Fresh pushes its Catalogue to the Ingestion.
- The Catalogue Sync carries it into HowiBuy.
- HowiBuy's language model classifies the products ahead of time.
- Lime Fresh's e-shop asks HowiBuy to assess products for a shopper.
- An operator reviews the Classifications and corrects some.
- The e-shop asks again, and the shopper votes on an Alternative.
- The e-shop assesses the shopper's basket, then registers its purchase.
- The e-shop hands the shopper over to HowiBuy's web application.
- Lime Fresh pushes a price change.

The terms in capitals are those of the [domain glossary](CONTEXT.md). The [specs](specs) hold the rules of each
feature. The outputs below come from a real run; the ids, the times and the keys differ in yours, and so may a few
of the model's replies (see step 4) and some Alternatives (see step 5).

| Who                    | Does                                           | With                              |
|------------------------|------------------------------------------------|-----------------------------------|
| The Retailer's backend | Pushes Feeds, gets tokens, registers purchases | its client's service token        |
| The e-shop             | Assesses products and baskets                  | the shopper's token               |
| The Catalogue Sync     | Carries Product Changes, runs classification   | its client's service token        |
| An operator            | Reviews and corrects Classifications           | a person's token, role `operator` |

## What you need

- JDK 25, Maven 3.9, Docker with Docker Compose, `curl` and `jq`. The scripts come in pairs, a bash one and a Node.js
  one that does the same without dependencies; Node.js is needed only for the latter.
- [Ollama](https://ollama.com) running locally, with the model HowiBuy uses by default: `ollama pull llama3.1:8b`.
  It is a small model that runs fast on a mid-range graphics card (8 GB); without one it runs on the CPU, more slowly.
  For an Ollama elsewhere, set `quarkus.langchain4j.ollama.productAssessment.base-url` in HowiBuy's
  `application.properties`.
- The Maven profile with the database settings, `th-local-postgres`, in `~/.m2/settings.xml` (see
  [Build properties](../../../../README.md#build-properties)).

## 1. A local stack

**Run every command from the project root.** Build everything, the Docker images too:

```shell
mvn package -Pdocker -DskipTests -DskipITs
```

Start Postgres and Keycloak, on empty volumes (see [Docker compose](../../../../README.md#docker-compose)):

```shell
docker compose -f tealhelix-docker/src/main/docker-compose/docker-compose-peripherals.yml -p tealhelix up -d
```

Start the Ingestion and then HowiBuy in dev mode, each in a terminal of its own:

```shell
mvn package -Pcatalogue-quarkus-dev,th-local-postgres -DskipTests
mvn package -Phowibuy-quarkus-dev,th-local-postgres -DskipTests
```

In dev mode both services seed Lime Fresh: the Retailer, and its Catalogue `lime-fresh-gr`, for Greece, in Greek and
English, read by the `jsonl` adapter. Lime Fresh's classification language is Greek, which decides between the
Classification Attempts of a product when they disagree. The IDM's development realm has Lime Fresh's client,
`lime_fresh`, the Catalogue Sync's, `catalogue-sync`, and an operator, `bob@krusty-krab.com`.

A few definitions save typing in the rest of the tutorial. The tutorial writes its files in the temporary directory
`W`. The development realm keeps the secrets of its clients in its file, and `secret_of` reads them from there; a real
Retailer gets its own secret from us. `howibuy_sql` runs SQL in HowiBuy's schema, and `catalogue_sync` runs the
Catalogue Sync with its secret:

```shell
W=$(mktemp -d)
I=tealhelix-architecture/src/scripts/integration
REALM=tealhelix-docker/tealhelix-docker-keycloak/src/main/docker/tealhelix-realm.json
secret_of() { jq -r --arg client "$1" '.clients[] | select(.clientId == $client) | .secret' "$REALM"; }
howibuy_sql() {
	docker exec -i -e PGOPTIONS='-c search_path=th_howibuy' tealhelix-postgresql-1 psql -U postgres -d tealhelix "$@"
}
catalogue_sync() {
	QUARKUS_OIDC_CLIENT_CREDENTIALS_SECRET=$(secret_of catalogue-sync) \
		java -jar catalogue-sync-cli-container/catalogue-sync-cli/target/quarkus-app/quarkus-run.jar "$@"
}
```

The IDM's tokens last five minutes. When a command answers `401`, get the token again.

## 2. Lime Fresh pushes its Catalogue

The Retailer's backend authenticates as its client, with the client credentials grant:

```shell
RETAILER_TOKEN=$($I/keycloak-auth-service.sh -u lime_fresh -p "$(secret_of lime_fresh)")
```

A Feed is the Catalogue as the Retailer's systems export it. HowiBuy reads it through an adapter, one per format; a
Retailer with a format of its own gets an adapter of its own. Lime Fresh's adapter reads JSON Lines, one product per
line. The test Feed, [`lime-fresh-gr-snapshot.jsonl`](../../scripts/integration/lime-fresh-gr-snapshot.jsonl), has
lines such as:

```json
{"productKey": "LF-3004", "names": {"el": "Σοκολάτα γάλακτος Lime Fresh 100 γρ.", "en": "Milk chocolate Lime Fresh 100 g"}, "characteristics": {"Βάρος": "100 γρ."}, "tags": ["Σοκολάτες"], "price": "1.20", "currency": "EUR"}
```

The product key is the Retailer's own, and it is how the e-shop names the product to HowiBuy later on. The product is
classified from its name in each of the Catalogue's languages, together with its characteristics and tags.

A Feed is a `SNAPSHOT` of the whole Catalogue, a `DELTA` with some of its products, new or changed, or a `DELETION`
of products taken off sale. The Ingestion stores the Feed, answers `202` at once, and processes it in an Ingestion
Run. `push-feed.sh` pushes the Feed and waits until its runs finish:

```shell
$I/push-feed.sh -a "$RETAILER_TOKEN" --catalogue lime-fresh-gr -t SNAPSHOT -f $I/lime-fresh-gr-snapshot.jsonl
```

```text
Feed accepted: http://localhost:8380/api/catalogue/v1/feeds/c929352d-...
Ingestion Runs not finished: 1
{
  "id": "c929352d-...",
  "feedType": "SNAPSHOT",
  ...
  "runs": [
    {
      "id": "...",
      "catalogueId": "lime-fresh-gr",
      "status": "DONE",
      "adapter": "jsonl",
      ...
      "counts": {
        "total": 25,
        "valid": 25,
        ...
      },
      ...
    }
  ]
}
```

A record that fails validation is rejected alone, and the rest of the Feed goes on;
`GET /api/catalogue/v1/ingestion-runs/{id}/rejects?limit=100` reads the rejects with their reasons. A Snapshot that
would take a large part of the Catalogue off sale is `HELD` until an operator confirms or discards it.

## 3. The Catalogue Sync carries it into HowiBuy

The Ingestion and HowiBuy have databases of their own. The Catalogue Sync, a command run by the operators, reads the
Product Changes from the Ingestion and writes them into HowiBuy:

```shell
catalogue_sync sync
```

Between the log lines of its start and stop, it prints:

```text
HowiBuy is up to date with the Ingestion, pages: 1, products: 25, cursor: 25
```

In HowiBuy a Retailer Product belongs to the Retailer, and its Listing in each Catalogue carries the price and whether
it is on sale:

```shell
howibuy_sql -c "
SELECT rp.product_key, n.name, l.price, l.currency, l.active
FROM th_retailer_product rp
JOIN th_retailer_product_name n ON n.retailer_product_id = rp.id AND n.lang = 'en'
JOIN th_listing l ON l.retailer_product_id = rp.id AND l.catalogue_id = 'lime-fresh-gr'
ORDER BY rp.product_key limit 5;"
```

```text
 product_key |                  name                  | price  | currency | active
-------------+----------------------------------------+--------+----------+--------
 LF-1001     | Fresh whole milk 3.5% Lime Fresh 1 l   | 1.3900 | EUR      | t
 LF-1002     | Strained yoghurt 10% Lime Fresh 1 kg   | 4.2000 | EUR      | t
 LF-1003     | Free-range eggs Lime Fresh 6 pcs       | 2.7900 | EUR      | t
 LF-1004     | Unsalted cow's butter Lime Fresh 250 g | 3.2000 | EUR      | t
 LF-1005     | Feta PDO Lime Fresh 400 g              | 5.6000 | EUR      | t
(5 rows)
```

## 4. HowiBuy classifies the products

A Classification matches a Retailer Product to one of WP3's Archetype Products, whose scores HowiBuy knows. It is made
ahead of time, so that an assessment looks the product up instead of interpreting its name while the shopper waits.
The Catalogue Sync's `classify` command has HowiBuy's language model classify the pending products, one Classification
Attempt per language a product is named in:

```shell
catalogue_sync classify
```

```text
The classification ended, products: 25, attempts: 50, matched: 38, no match: 8, malformed replies: 4, failures: 0, elapsed: 0:00:44
```

A product's Classification is resolved from its attempts. When they disagree, the attempt in the Retailer's
classification language wins, and the Classification is flagged for review. A reply of the model that names no
candidate is malformed and records no attempt; a product left with no attempt stays pending. The query below shows
each product's latest attempt by the model in each language and its Classification, empty when there is none:

```shell
howibuy_sql <<'SQL'
SELECT rp.product_key AS key,
       left(el.name, 26) AS llm_el,
       left(en.name, 26) AS llm_en,
       left(case when c.retailer_product_id is not null then coalesce(a.name, '(no match)') end, 26) AS classification,
       c.classifier,
       c.needs_review AS review
FROM th_catalogue cat
JOIN th_retailer_product rp ON rp.retailer_id = cat.retailer_id
LEFT JOIN th_classification c ON c.retailer_product_id = rp.id
LEFT JOIN th_archetype_product a ON a.id = c.archetype_product_id
LEFT JOIN lateral (
	SELECT coalesce(ap.name, '(no match)') AS name
	FROM th_classification_attempt t LEFT JOIN th_archetype_product ap ON ap.id = t.archetype_product_id
	WHERE t.retailer_product_id = rp.id AND t.lang = 'el' AND t.classifier = 'LLM'
	ORDER BY t.created_at DESC LIMIT 1
) el ON true
LEFT JOIN lateral (
	SELECT coalesce(ap.name, '(no match)') AS name
	FROM th_classification_attempt t LEFT JOIN th_archetype_product ap ON ap.id = t.archetype_product_id
	WHERE t.retailer_product_id = rp.id AND t.lang = 'en' AND t.classifier = 'LLM'
	ORDER BY t.created_at DESC LIMIT 1
) en ON true
WHERE cat.id = 'lime-fresh-gr'
ORDER BY rp.product_key;
SQL
```

```text
   key   |           llm_el           |           llm_en           |       classification       | classifier | review
---------+----------------------------+----------------------------+----------------------------+------------+--------
 LF-1001 | Milk, semi-skimmed, pasteu | Milk, semi-skimmed, pasteu | Milk, semi-skimmed, pasteu | LLM        | f
 LF-1002 | Yogurt, fermented milk or  | Yogurt, fermented milk or  | Yogurt, fermented milk or  | LLM        | f
 LF-1003 | Egg, raw                   | Egg, raw                   | Egg, raw                   | LLM        | f
 LF-1004 | Condensed milk, without su |                            | Condensed milk, without su | LLM        | f
 LF-1005 | Feta-type cheese from cow' | Feta cheese, from ewe's mi | Feta-type cheese from cow' | LLM        | t
 LF-1006 | Semi-hard cheese, from ewe | Fontina cheese, from cow's | Semi-hard cheese, from ewe | LLM        | t
 LF-2001 |                            | (no match)                 | (no match)                 | LLM        | f
 LF-2002 | Orange, pulp, raw          | Orange, pulp, raw          | Orange, pulp, raw          | LLM        | f
 LF-2003 |                            |                            |                            |            |
 LF-3001 | (no match)                 | (no match)                 | (no match)                 | LLM        | f
 LF-3002 | Lentil, dried              | Lentil, blond, dried       | Lentil, dried              | LLM        | t
 LF-3003 | Honey                      | Kebab sauce, prepacked     | Honey                      | LLM        | t
 LF-3004 | Milk chocolate bar         | Milk chocolate bar         | Milk chocolate bar         | LLM        | f
 LF-3005 | Dark chocolate bar, less t | Dark chocolate bar, less t | Dark chocolate bar, less t | LLM        | f
 LF-3006 | Tuna, in sunflower oil, ca | Tuna, in sunflower oil, ca | Tuna, in sunflower oil, ca | LLM        | f
 LF-3007 | Hard candy and lollipop    | Baking powder or raising a | Hard candy and lollipop    | LLM        | t
 LF-3008 | Coffee, ground             | (no match)                 | Coffee, ground             | LLM        | t
 LF-4001 | Bread, French bread, (bagu | Brioche sandwich bread, pr | Bread, French bread, (bagu | LLM        | t
 LF-5001 | Merguez sausage, pure beef | Beef, minced steak, 5% fat | Merguez sausage, pure beef | LLM        | t
 LF-5002 | Pork liver pâté            | Lamb, leg, roasted/baked   | Pork liver pâté            | LLM        | t
 LF-5003 | Chicken, leg, meat and ski | Chicken, breast, without s | Chicken, leg, meat and ski | LLM        | t
 LF-5004 | Sausage meat, pure pork, r | Pork, chop, raw            | Sausage meat, pure pork, r | LLM        | t
 LF-6001 | Wine, red                  | Wine, red                  | Wine, red                  | LLM        | f
 LF-7001 | (no match)                 | (no match)                 | (no match)                 | LLM        | f
 LF-7002 | (no match)                 | (no match)                 | (no match)                 | LLM        | f
(25 rows)
```

A small local model gets most plain products right. It does worse on other products, such as meats, depending on
language. Inconsistent classifications are marked for review ("t" in the last column). Most of its replies are the same
on every run, but not all, so a few rows of your table may differ. The potatoes (LF-2003) stay pending because both
replies were malformed, and stay so when `classify` runs again.

## 5. The e-shop assesses products for a shopper

The e-shop calls HowiBuy on behalf of its shopper. The Retailer's backend exchanges its own token for one of the
shopper, named by a correlation id, the Retailer's own id for the shopper, and the Catalogue the shopper buys from.
HowiBuy knows the shopper only by the Retailer and the correlation id; a new one creates the shopper. The
token lasts an hour:

```shell
RETAILER_TOKEN=$($I/keycloak-auth-service.sh -u lime_fresh -p "$(secret_of lime_fresh)")
SHOPPER_TOKEN=$($I/correlation-id.sh -c tutorial-shopper-1 --catalogue lime-fresh-gr -a "$RETAILER_TOKEN")
```

The e-shop asks for the assessment of up to 400 products at once, by their product keys, in the language to answer
in. `assess_all` asks for all the products of the Feed, and `assessment_table` turns the answer into a table, with the
Recommendation or the reason of the failure, the scientific Overall Score of the product, the Archetype Product it is
classified as and the Alternatives, with their Substitutability:

```shell
assess_all() {
	curl -s -H "Authorization: Bearer $SHOPPER_TOKEN" -H "Content-Type: application/json" \
		-d "{\"language\": \"en\", \"productKeys\": $(jq -sc 'map(.productKey)' $I/lime-fresh-gr-snapshot.jsonl)}" \
		http://localhost:8180/api/howibuy/v1/assessment/product/multi
}
assessment_table() {
	jq -r '.assessments[] | [
		.productKey, (.failureReason // .recommendation),
		(.referenceOverallScore | if . then (. * 1000 | round / 1000 | tostring) else "" end),
		(.diagnostics.archetypeProductName // "" | .[0:40]),
		([.alternatives[]? | "\(.product.productKey) (\(.substitutability))"] | join(", "))
	] | @tsv' "$1" | column -t -s $'\t'
}
assess_all > $W/assessment-1.json
assessment_table $W/assessment-1.json
```

```text
LF-1001  GOOD_ENOUGH            0.921  Milk, semi-skimmed, pasteurised
LF-1002  GOOD_ENOUGH            0.895  Yogurt, fermented milk or dairy specialt
LF-1003  GOOD_ENOUGH            0.846  Egg, raw
LF-1004  GOOD_ENOUGH            0.811  Condensed milk, without sugar, whole
LF-1005  RECOMMENDED            0.739  Feta-type cheese from cow's milk          LF-1002 (4), LF-1001 (3)
LF-1006  RECOMMENDED            0.701  Semi-hard cheese, from ewe's milk         LF-1005 (5), LF-1002 (4), LF-1001 (3)
LF-2001  NO_MATCHING_ARCHETYPE
LF-2002  GOOD_ENOUGH            0.895  Orange, pulp, raw
LF-2003  NOT_CLASSIFIED
LF-3001  NO_MATCHING_ARCHETYPE
LF-3002  GOOD_ENOUGH            0.814  Lentil, dried
LF-3003  GOOD_ENOUGH            0.818  Honey
LF-3004  RECOMMENDED            0.675  Milk chocolate bar                        LF-3007 (5), LF-1002 (3)
LF-3005  RECOMMENDED            0.721  Dark chocolate bar, less than 70% cocoa   LF-3007 (5), LF-1002 (3)
LF-3006  RECOMMENDED            0.763  Tuna, in sunflower oil, canned, drained   LF-1003 (3)
LF-3007  GOOD_ENOUGH            0.817  Hard candy and lollipop
LF-3008  GOOD_ENOUGH            0.876  Coffee, ground
LF-4001  GOOD_ENOUGH            0.892  Bread, French bread, (baguette or ball),
LF-5001  RECOMMENDED            0.598  Merguez sausage, pure beef, raw           LF-5003 (5), LF-1003 (4), LF-3002 (3)
LF-5002  RECOMMENDED            0.587  Pork liver pâté                           LF-1005 (4), LF-3002 (3)
LF-5003  RECOMMENDED            0.639  Chicken, leg, meat and skin, raw          LF-1003 (4), LF-3002 (3)
LF-5004  RECOMMENDED            0.619  Sausage meat, pure pork, raw              LF-1003 (4), LF-3002 (3)
LF-6001  NO_ALTERNATIVE         0.714  Wine, red
LF-7001  NO_MATCHING_ARCHETYPE
LF-7002  NO_MATCHING_ARCHETYPE
```

A product whose scientific Overall Score reaches the Gate, 0.80, is `GOOD_ENOUGH`, and no Alternative is sought. For
any other, HowiBuy looks for Alternatives among the products of the shopper's Catalogue, in three Pools: those of the
categories that may stand in for the product's at Substitutability 5, 4 and 3, and that score strictly higher. One
Alternative is drawn from each Pool that is not empty, the draw favouring the products that score higher on the
shopper's own Weighting Profile. The answer is `RECOMMENDED` when some Pool has a product, as for the cheeses, the
chocolates and the meats, and `NO_ALTERNATIVE` when none does, as for the wine. A product that HowiBuy cannot identify
fails, with `NO_MATCHING_ARCHETYPE` when its Classification matched nothing and `NOT_CLASSIFIED` when it has none yet.

The mistakes of the classification show. Here is the dark chocolate's assessment:

```shell
jq '.assessments[] | select(.productKey == "LF-3005") | del(.alternatives[].feedbackKey)' $W/assessment-1.json
```

```json
{
  "productKey": "LF-3005",
  "type": "SUCCESS",
  "failureReason": null,
  "recommendation": "RECOMMENDED",
  "referenceOverallScore": 0.7213947797859488,
  "alternatives": [
    {
      "archetype": {
        "id": "b421a4cf-549a-564b-8f4e-0a46c388461c",
        "name": "Hard candy and lollipop",
        "l1Category": "Sugar and confectionary",
        "l2Category": "Confectionery (non-chocolate)",
        "l3Category": "Candies, with sugar"
      },
      "substitutability": 5,
      "overallScore": 0.8169149359536622,
      "mostImprovedDimension": "ENVIRONMENT",
      "explanation": "Biggest improvement in environmental impact",
      "product": {
        "productKey": "LF-3007",
        "name": "Baking powder Lime Fresh 3 x 20 g",
        "language": "en",
        "price": 0.85,
        "currency": "EUR"
      }
    },
    {
      "archetype": {
        "id": "f21682c6-340e-50d1-ab60-0b11e34c7b34",
        "name": "Yogurt, fermented milk or dairy specialty, w fruits, with sugar",
        "l1Category": "Milk and dairy products",
        "l2Category": "Fermented milk products",
        "l3Category": "Yoghurt, cow milk, with fruit"
      },
      "substitutability": 3,
      "overallScore": 0.8949889889613151,
      "mostImprovedDimension": "HEALTH",
      "explanation": "Biggest improvement in Nutri-Score",
      "product": {
        "productKey": "LF-1002",
        "name": "Strained yoghurt 10% Lime Fresh 1 kg",
        "language": "en",
        "price": 4.2,
        "currency": "EUR"
      }
    }
  ],
  "diagnostics": {
    "retailerProductId": "cd019361-b5c0-4670-81ce-91030456e328",
    "classifier": "LLM",
    "needsReview": false,
    "pending": false,
    "archetypeProductId": "0a852adc-aa60-5ed7-a5c8-97a754ecfa16",
    "archetypeProductName": "Dark chocolate bar, less than 70% cocoa"
  }
}
```

Each Alternative is a product of the Catalogue, with its price, standing for the Archetype Product it is classified
as. The baking powder, classified as a hard candy, stands in for the dark chocolate at Substitutability 5, and so it is
offered as the better choice. Each Alternative names its Most Improved Dimension with an Explanation in the shopper's
language, and carries a Feedback Key, removed above for brevity. The `diagnostics` tell how the product was
identified.

The draw is random, seeded by the shopper's internal id, which your stack generates, and the product. The
same shopper asking about the same product gets the same Alternatives, but where a Pool holds several
products, yours may differ from those above. The Pool of the dark chocolate at Substitutability 5 holds the baking
powder alone; the Pool of the milk chocolate holds the baking powder and the dark chocolate, and the draw favours the
baking powder, which scores higher.

## 6. An operator reviews the Classifications

The operators look after the Classifications. An operator is a person of the IDM with the role `operator`; the
development realm has one:

```shell
OPERATOR_TOKEN=$(tealhelix-architecture/src/scripts/keycloak-auth.sh -u bob@krusty-krab.com -p bob)
```

HowiBuy lists the Classifications to review, those whose attempts disagree, with the product's names and the attempts:

```shell
curl -s -H "Authorization: Bearer $OPERATOR_TOKEN" \
	"http://localhost:8180/api/howibuy/v1/classifications/review?limit=50" \
	| jq -r '.[] | .names.en,
		(.attempts[] | "  \(.language) \(.classifier): \(.diagnostics.archetypeProduct // "(no match)")")'
```

```text
Feta PDO Lime Fresh 400 g
  en LLM: Feta cheese, from ewe's milk
  el LLM: Feta-type cheese from cow's milk
Graviera of Crete PDO Lime Fresh 300 g
  en LLM: Fontina cheese, from cow's milk
  el LLM: Semi-hard cheese, from ewe's milk
...
Baking powder Lime Fresh 3 x 20 g
  en LLM: Baking powder or raising agent
  el LLM: Hard candy and lollipop
...
Fresh leg of lamb, loose
  en LLM: Lamb, leg, roasted/baked
  el LLM: Pork liver pâté
...
```

The products still pending are listed too, with the input hash that an attempt at them must name:

```shell
curl -s -H "Authorization: Bearer $OPERATOR_TOKEN" \
	"http://localhost:8180/api/howibuy/v1/classifications/pending?limit=50" | jq
```

```json
[
  {
    "retailerProductId": "bbed3c71-5c12-4891-8aad-fe4af4fd1848",
    "inputHash": "e43e2ede8a001b90ff91bab79a99f5d9350c86593fdd29c788214059328a139e",
    "languages": [
      "el",
      "en"
    ]
  }
]
```

The operator corrects a Classification with a Manual Classification Attempt. A Manual attempt outweighs those of the
model, so it settles the review. The query below makes the bodies of five attempts, each from a product key and the
name of the right Archetype Product, and the loop posts them; each call answers `204`.

```shell
howibuy_sql -At > $W/manual-attempts.jsonl <<'SQL'
SELECT json_build_object(
	'retailerProductId', rp.id,
	'inputHash', rp.input_hash,
	'language', 'el',
	'classifier', 'MANUAL',
	'classifierVersion', 'tutorial',
	'archetypeProductId', a.id)
FROM (values
	('LF-5002', 'Lamb, leg, raw'),
	('LF-5001', 'Beef, minced steak, 15% fat, raw'),
	('LF-3007', 'Baking powder or raising agent'),
	('LF-3001', 'Olive oil, extra virgin'),
	('LF-2003', 'Potato, peeled, raw')
) AS fix(product_key, archetype)
JOIN th_catalogue cat ON cat.id = 'lime-fresh-gr'
JOIN th_retailer_product rp ON rp.retailer_id = cat.retailer_id AND rp.product_key = fix.product_key
JOIN th_archetype_product a ON a.name = fix.archetype;
SQL
while read -r body; do
	curl -s -o /dev/null -w "%{http_code}\n" -H "Authorization: Bearer $OPERATOR_TOKEN" \
		-H "Content-Type: application/json" -d "$body" http://localhost:8180/api/howibuy/v1/classification-attempts
done < $W/manual-attempts.jsonl
```

The review list is down to eight, and nothing is pending. Running the query of step 4 again shows the five products
with the classifier `MANUAL`:

```text
 LF-2003 |                            |                            | Potato, peeled, raw        | MANUAL     | f
 LF-3001 | (no match)                 | (no match)                 | Olive oil, extra virgin    | MANUAL     | f
 LF-3007 | Hard candy and lollipop    | Baking powder or raising a | Baking powder or raising a | MANUAL     | f
 LF-5001 | Merguez sausage, pure beef | Beef, minced steak, 5% fat | Beef, minced steak, 15% fa | MANUAL     | f
 LF-5002 | Pork liver pâté            | Lamb, leg, roasted/baked   | Lamb, leg, raw             | MANUAL     | f
```

An Expert attempt, from a domain source such as WP3, is recorded the same way, with the classifier `EXPERT`; it
outweighs the model's and is outweighed by a Manual one. After the classifier improves, an operator reopens the
Classifications of its earlier version, and `classify` classifies those products again; see
[Classifying the pending products](../../../../catalogue-sync-cli-container/README.md#classifying-the-pending-products)
in the README of the Catalogue Sync.

## 7. The e-shop assesses again, and the shopper votes

The same request as in step 5:

```shell
assess_all > $W/assessment-2.json
assessment_table $W/assessment-2.json
```

now answers, in the rows of the corrected products and of the chocolates:

```text
LF-2003  GOOD_ENOUGH            0.928  Potato, peeled, raw
LF-3001  GOOD_ENOUGH            0.885  Olive oil, extra virgin
LF-3004  RECOMMENDED            0.675  Milk chocolate bar                        LF-3005 (5), LF-1002 (3)
LF-3005  RECOMMENDED            0.721  Dark chocolate bar, less than 70% cocoa   LF-1002 (3)
LF-3007  NO_SCORE                      Baking powder or raising agent
LF-5001  RECOMMENDED            0.631  Beef, minced steak, 15% fat, raw          LF-5003 (5), LF-1003 (4), LF-3002 (3)
LF-5002  RECOMMENDED            0.516  Lamb, leg, raw                            LF-5001 (5), LF-1003 (4), LF-3002 (3)
```

The baking powder is `NO_SCORE`: it has no Nutri-Score, so HowiBuy says nothing of it, and it is no longer offered
in place of the chocolates. The Pool of the milk chocolate at Substitutability 5 now holds the dark chocolate alone,
which is offered. The potatoes and the olive oil are `GOOD_ENOUGH`. The leg of lamb, now known for what it is,
scores lowest of all, and its Alternatives improve most on its environmental impact.

The shopper may tell whether an Alternative is useful, with the Feedback Key it came with, and a comment if they wish.
The e-shop sends the vote with the shopper's token, and HowiBuy answers `204`:

```shell
FEEDBACK_KEY=$(jq -r '.assessments[] | select(.productKey == "LF-3004") | .alternatives[0].feedbackKey' \
	$W/assessment-2.json)
curl -s -o /dev/null -w "%{http_code}\n" -H "Authorization: Bearer $SHOPPER_TOKEN" -H "Content-Type: application/json" \
	-d "{\"feedbackKey\": \"$FEEDBACK_KEY\", \"vote\": \"USEFUL\", \"comment\": \"I like dark chocolate too\"}" \
	http://localhost:8180/api/howibuy/v1/assessment/product/feedback
```

The vote is `USEFUL` or `NOT_USEFUL`. A later vote with the same key replaces the earlier one. The votes are kept for
research and are not read back through the API (see [spec 007](specs/007-alternative-feedback)).

## 8. The basket, before and after the purchase

Before the purchase, the e-shop may assess the shopper's basket as a whole. Nothing is stored:

```shell
BASKET='["LF-1001", "LF-1005", "LF-2001", "LF-3004", "LF-3007", "LF-5002", "LF-7001"]'
curl -s -H "Authorization: Bearer $SHOPPER_TOKEN" -H "Content-Type: application/json" \
	-d "{\"language\": \"en\", \"productKeys\": $BASKET}" http://localhost:8180/api/howibuy/v1/assessment/basket | jq
```

```json
{
  "type": "ASSESSED",
  "basketMatch": "GOOD",
  "basketMatchLabel": "Good match",
  "intervention": null,
  "problematicProductKeys": [
    "LF-5002",
    "LF-3004",
    "LF-1005"
  ],
  "totalXp": 0,
  "xpValue": 10,
  "streak": 0,
  "streakEffect": "EXTEND",
  "earnedBadges": []
}
```

The Basket Match tells how well the basket matches the shopper's own priorities. The Problematic Products, those at a
scientific Overall Score of 0.8 or less, come lowest first. The products that cannot be judged, here the tomatoes, the
baking powder and the sponges, are left out and do not count against the shopper. The basket would earn 10 XP, for
the milk, and extend the shopper's Streak.

Once the shopper has paid, the Retailer's backend registers the purchase with its own token, naming the shopper by the
correlation id. It must do so exactly once per purchase, since every call is another purchase. The time of the
purchase is in ISO-8601, with the shop's offset from UTC, which decides the month the purchase counts in; `date`
prints the offset as `+0200`, and `sed` writes it `+02:00`:

```shell
RETAILER_TOKEN=$($I/keycloak-auth-service.sh -u lime_fresh -p "$(secret_of lime_fresh)")
PURCHASED_AT=$(date +%Y-%m-%dT%H:%M:%S%z | sed 's/\(..\)$/:\1/')
curl -s -H "Authorization: Bearer $RETAILER_TOKEN" -H "Content-Type: application/json" \
	-d "{\"correlationId\": \"tutorial-shopper-1\", \"catalogueId\": \"lime-fresh-gr\",
		\"purchasedAt\": \"$PURCHASED_AT\", \"language\": \"en\", \"productKeys\": $BASKET}" \
	http://localhost:8180/api/howibuy/v1/assessment/basket/purchase | jq '{totalXp, xpValue, streak, earnedBadges}'
```

```json
{
  "totalXp": 10,
  "xpValue": 10,
  "streak": 1,
  "earnedBadges": []
}
```

The rules of the XP, the Streak and the Badges are in [spec 005](specs/005-basket-gamification).

## 9. The shopper goes over to the web application

HowiBuy's web application, [howibuy-front](https://github.com/TealHelixEU/howibuy-front), shows the shopper their
dashboard and the Sustainable Food Compass. Started with `npm install` and `npm run dev`, it listens on
`http://localhost:5175`. The Retailer's backend hands the shopper over with a ticket, which `handover.sh` asks for and
puts in the address of the web application:

```shell
RETAILER_TOKEN=$($I/keycloak-auth-service.sh -u lime_fresh -p "$(secret_of lime_fresh)")
$I/handover.sh -c tutorial-shopper-1 -a "$RETAILER_TOKEN" -f http://localhost:5175/
```

```text
http://localhost:5175/#ticket=...
```

The ticket can be redeemed once, within a minute, for the token of a session of the shopper. Opened in the browser,
the address shows the dashboard of `tutorial-shopper-1`, with the purchase of step 8. Without the web application,
`curl` redeems a ticket the way it does:

```shell
TICKET=$($I/handover.sh -c tutorial-shopper-1 -a "$RETAILER_TOKEN")
SESSION_TOKEN=$(curl -s -H "Content-Type: application/json" -d "{\"ticket\": \"$TICKET\"}" \
	http://localhost:8180/api/howibuy/v1/handoff/redeem | jq -r .access_token)
curl -s -H "Authorization: Bearer $SESSION_TOKEN" \
	"http://localhost:8180/api/howibuy/v1/dashboard?month=$(date +%Y-%m)" \
	| jq '{xpTotal, streak, purchasedBasketCount}'
```

```json
{
  "xpTotal": 10,
  "streak": 1,
  "purchasedBasketCount": 1
}
```

## 10. Lime Fresh changes a price

Lime Fresh puts the dark chocolate on offer, at 1.35 instead of 1.60, and pushes a Delta with that one product,
[`lime-fresh-gr-delta.jsonl`](../../scripts/integration/lime-fresh-gr-delta.jsonl). The Catalogue Sync carries the
change into HowiBuy:

```shell
RETAILER_TOKEN=$($I/keycloak-auth-service.sh -u lime_fresh -p "$(secret_of lime_fresh)")
$I/push-feed.sh -a "$RETAILER_TOKEN" --catalogue lime-fresh-gr -t DELTA -f $I/lime-fresh-gr-delta.jsonl \
	| jq -c '.runs[] | {status, counts}'
catalogue_sync sync
```

```text
Feed accepted: http://localhost:8380/api/catalogue/v1/feeds/1c7c76d2-...
Ingestion Runs not finished: 1
{"status":"DONE","counts":{"total":1,"valid":1,"rejected":0,"added":0,"changed":1,"unchanged":0,"missing":0,"deactivated":0}}
HowiBuy is up to date with the Ingestion, pages: 1, products: 1, cursor: 26
```

The milk chocolate's Alternative now costs less:

```shell
curl -s -H "Authorization: Bearer $SHOPPER_TOKEN" -H "Content-Type: application/json" \
	-d '{"language": "en", "productKey": "LF-3004"}' http://localhost:8180/api/howibuy/v1/assessment/product/single \
	| jq '.alternatives[0].product'
```

```json
{
  "productKey": "LF-3005",
  "name": "Dark chocolate 75% cocoa Lime Fresh 100 g",
  "language": "en",
  "price": 1.35,
  "currency": "EUR"
}
```

A price is not part of what a product is classified from, so the dark chocolate keeps its Classification. A new
product, or one whose names, characteristics or tags change, is pending until `classify` classifies it.

## Further

The services describe their APIs in OpenAPI, with a Swagger UI: [HowiBuy](http://localhost:8180/api/howibuy/v1/swagger)
and [the Ingestion](http://localhost:8380/api/catalogue/v1/swagger).
The scripts of the tutorial, with their Node.js twins, are in
[`src/scripts/integration`](../../scripts/integration).
