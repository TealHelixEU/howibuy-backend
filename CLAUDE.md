# TealHelix — Claude project notes

Multi-module Maven backend for TealHelix (sustainable-food labelling). Java 25, Quarkus, Hibernate Reactive on Postgres,
RESTEasy Reactive, Keycloak for IDM, Liquibase for schema.

For build/run/DB details, see [README.md](README.md) and [PORTS.md](PORTS.md). This file is for the things that aren't
obvious from reading the code or the README.

## Required Reading
Before making code changes, read:
- `tealhelix-architecture/src/site/markdown/CodingConventions.md`

Treat `tealhelix-architecture/src/site/markdown/CodingConventions.md` as authoritative for coding style and conventions.

## Module layout

```
tealhelix/
├── tealhelix-architecture/        Pure domain model (entities, value types). No framework deps.
│   ├── catalogue-model/           Retailer Catalogue types shared by Ingestion, Catalogue Sync and HowiBuy
│   ├── catalogue-model-testutils/ Framework-free test utilities of the Catalogue types
│   ├── howibuy-model/             HowiBuy domain entities
│   ├── howibuy-model-testutils/   Framework-free test utilities of the HowiBuy types
│   ├── howibuy-model-json/        Map the HowiBuy model to JSON with Jackson
│   └── src
│       └── site
│           └── markdown
│               └── adr           The directory to put Architecture Decision Records
├── tealhelix-common/             Cross-microservice infrastructure. No Quarkus deps outside deployment modules.
│   ├── tealhelix-common-types/                  Shared value types (Email, UserId, ...)
│   ├── tealhelix-common-types-json/             Map the shared value types to JSON with Jackson
│   ├── tealhelix-common-dao-reactive/           Persistence abstraction interfaces (ReactivePersistenceContext, ...)
│   ├── tealhelix-common-dao-reactive-hibernate/ Hibernate-Reactive implementation of the above
│   ├── tealhelix-common-services/               Service interfaces shared across microservices (UserService, ...)
│   ├── tealhelix-common-services-impl/          Implementations of the above
│   ├── tealhelix-common-web/                    JAX-RS infrastructure (exception mappers, IdmRealmRoles, ...)
│   └── tealhelix-common-testutils/              Test resources & utilities (Postgres/Keycloak Testcontainers, @InjectPostgres, ...)
├── catalogue-container/          The Ingestion of Retailer Catalogues (own deployable and DB schema, see ADR 0006)
│   ├── catalogue-dao/                    DAO interfaces
│   ├── catalogue-dao-hibernate-reactive/ Hibernate-Reactive DAO impls + Liquibase changelog of the Ingestion schema (IN_ tables)
│   ├── catalogue-feeds/                  The adapter contract (FeedReader) and the adapters, one package per adapter
│   ├── catalogue-service-interfaces/     Service interfaces
│   ├── catalogue-services/               Service implementations, the feed store, the processing of the Feeds
│   ├── catalogue-jaxrs/                  JAX-RS resources
│   ├── catalogue-testutils/              Module-specific test utilities (@WithCatalogueDb, @WithCatalogueDbAndKeycloak)
│   └── catalogue/                        Quarkus deployable
├── catalogue-sync-cli-container/ The Catalogue Sync, which carries the Product Changes from the Ingestion into HowiBuy
│   ├── catalogue-sync-cli/ Quarkus command-mode deployable, REST clients of both services, no database
│   └── catalogue-sync-e2e/ End-to-end tests (failsafe, `mvn verify`): the three deployables as processes
├── howibuy-container/            The HowiBuy microservice
│   ├── howibuy-dao/                    DAO interfaces
│   ├── howibuy-dao-hibernate-reactive/ Hibernate-Reactive DAO impls + Liquibase changelog
│   ├── howibuy-service-interfaces/     Service interfaces
│   ├── howibuy-services/               Service implementations
│   ├── howibuy-jaxrs/                  JAX-RS resources, HowiBuy's own JWT authentication (JwtAuthenticationFilter, TokenHelper, ...)
│   └── howibuy/                        Quarkus deployable (ties everything together)
├── tealhelix-coverage/           The coverage report over all modules; in the build only with -Pcoverage (see README)
└── tealhelix-docker/             Dockerfiles + docker-compose
    ├── tealhelix-docker-postgres/
    └── tealhelix-docker-keycloak/
```

Dependency rule: only the `*-deployable` modules (`howibuy/`, `catalogue/`, `catalogue-sync-cli/`) and `*-testutils` may depend on Quarkus.
Everything else stays framework-agnostic so the artifacts remain reusable. When upgrading a dependency whose version is
dictated by Quarkus, look for the XML comment marker next to its `version.*` property in the root [pom.xml](pom.xml) and
bump the bundle together.

`catalogue-*` and the `howibuy-*`/`sfc-*` modules never depend on each other; a `bannedDependencies` rule in each
container pom enforces it. The Catalogue Sync knows both only through HTTP, so the `catalogue-sync-cli` pom bans all of
them. The modules of `tealhelix-architecture` are common ground that every container may use, so
the rule lists them as exceptions; add a new architecture module to those lists.

Mutiny (`io.smallrye.mutiny`) is exempt from that rule — see Dependencies rule 5 in
[CodingConventions.md](tealhelix-architecture/src/site/markdown/CodingConventions.md).

## Reactive programming style

- The class `UniComprehensions` contains many overloads of two basic functions, `forc` and `forcm`, that try to imitate
  Scala's for comprehensions. Use these methods in preference over `Uni.flatMap` chains. Do not hesitate to add missing
  overloads, using the existing ones as templates. `forc` for chains of `Uni.flatMap`, `forcm` for the same chains that
  require a simple `map` operation at the end.
- Never chain a `Uni` once per item of an unbounded collection (`u = u.chain(() -> tx.persist(item))` in a loop). Calls
  that complete at once, like `persist` of an entity with an assigned id, nest one level per item, and a few hundred
  items overflow the stack of the event loop; Mutiny swallows the `StackOverflowError` and the transaction hangs without
  a trace. Do the per-item work in memory and make one call (`persistAll`, `removeAll`), and give the DAO tests one case
  at least as large as the production batch or page.

## Persistence

- All persistence goes through `ReactivePersistenceContextFactory.withTransaction(tx -> ...)` or
  `.withoutTransaction(em -> ...)`. Don't reach for `Mutiny.SessionFactory` directly outside
  `tealhelix-common-dao-reactive-hibernate`.
- DAO methods take a `ReactivePersistenceContext` / `ReactivePersistenceTxContext` as their first parameter — the
  service composes the transaction boundary, the DAO doesn't.
- A `withTransaction`/`withoutTransaction` called *inside* another one's lambda reuses the outer session (Mutiny's
  `SessionFactory` keeps it on the Vert.x context). After a failed flush that session is unusable, so work that must
  recover from a DB error has to run *after* the outer call completes, not inside it (see
  `UserServiceImpl.findOrCreateUserFromValidIdmId`).
- Hibernate Reactive runs only on the Vert.x event loop. Code that must block (the Ingestion reading a Feed's body)
  makes its reactive calls through `UniAwaiter`, which the deployable implements with `VertxContextSupport`.
- IDs follow a pattern: a domain interface (`UserId`) + an implementation (`UserIdImpl`) + test utilities
  (`UserIdTestUtils`). Same for `RetailerId`, `Email`, etc. Don't introduce a new ID type without all three.
- An external IDM identifier (the `sub` claim from Keycloak) is **not** the same as the internal `UserId`.
  `UserService.findOrCreateUserFromValidIdmId` translates IDM → internal, creating the `TH_USER_PROFILE` row the first
  time a Keycloak user shows up (any Keycloak user may use the app; no retailer or correlation id needed);
  `requireUserWithId` is for already-internal IDs (e.g. impersonation tokens we issued ourselves). `TokenHelperImpl`
  picks between the two based on whether the JWT is impersonated.

## Liquibase

- The aggregating changelog root lives in the `howibuy` deployable
  (`howibuy-container/howibuy/src/main/resources/db.changelog.xml`) because Quarkus runs one changelog per datasource
  and SFC shares HowiBuy's datasource. It `<include>`s one per-module changelog per bounded context, each owned by its
  own DAO-impl module:
  - `howibuy.db.changelog.xml` (in `howibuy-dao-hibernate-reactive`) includes the HowiBuy per-version files under
    `changelogs/v1.0.0/`.
  - `sfc.db.changelog.xml` (in `sfc-dao-hibernate-reactive`) owns the Sustainable Food Compass changesets.
  - Each module owns only its own changesets; add new SFC/HowiBuy changesets to the respective per-module changelog,
    never to the deployable's root.
- The Ingestion has a database schema of its own (`th_catalogue`, `IN_` tables), so the `catalogue` deployable owns a
  second aggregating root (`catalogue-container/catalogue/src/main/resources/db.changelog.xml`), which includes
  `catalogue.db.changelog.xml` from `catalogue-dao-hibernate-reactive`.
- **For changes that belong to the same epic/ticket, merge new changesets into the existing per-epic file rather than
  creating a new one.** Minimize the number of new changeset files.
- The `dev` context loads development seed data — activate with `-Dliquibase.contexts=dev` on the `dbupdate-howibuy` profile.

## Running things

Common invocations that actually work (the project has install-skipped Docker modules, so `-am` from the project root is usually necessary):

```bash
# Build everything (no Docker images)
mvn package

# Build everything including Docker images
mvn package -Pdocker

# Run a single test in howibuy (note -am to pull in the install-skipped tealhelix-docker-* modules,
# and -Dsurefire.failIfNoSpecifiedTests=false so upstream modules without a matching test don't fail the run)
mvn test -pl howibuy-container/howibuy -am \
    -Dtest=CorrelationIdWorkflowTest \
    -Dsurefire.failIfNoSpecifiedTests=false

# Apply Liquibase to a local DB (needs a Maven profile in ~/.m2/settings.xml — see README)
mvn process-resources -Pdbupdate-howibuy,th-local-postgres

# Dev mode for HowiBuy
mvn -Phowibuy-quarkus-dev,th-local-postgres
```

Ports (see [PORTS.md](PORTS.md)): HowiBuy HTTP 8180 / test 8181 / debug 5105; Keycloak 8280; catalogue HTTP 8380 /
test 8381 / debug 5305.

## Testing

- Unit tests for services use **Mockito + Weld JUnit5 (`@EnableAutoWeld`, `@AddBeanClasses`)**, with
  `MockReactivePersistenceContextFactory` standing in for the DB. Use this style when the system under test is mostly
  programmatic logic.
- Integration / workflow tests use `@QuarkusTest` with `PostgresAndKeycloakTestResource` (Testcontainers Postgres + a
  real Keycloak container). Use this style when the DB interactions are non-trivial. Example: `CorrelationIdWorkflowTest`.
- `@InjectPostgres` / `@InjectKeycloak` inject the running containers when you need to talk to them directly (e.g., to
  fetch a real access token from Keycloak before hitting the app).
- Declare Testcontainers resources with `@WithTestResource`, not the deprecated `@QuarkusTestResource` (which is
  **global by default** and lets one test's resources leak into every other test). Its default scope
  `MATCHING_RESOURCES` groups tests requesting the same resource + args onto one Quarkus instance — fewer restarts —
  while keeping unrelated resources (e.g. Keycloak) out. To share a resource across several tests, wrap it in a
  composed meta-annotation so the args stay identical and grouping holds — e.g. `@WithCompassDb` (Postgres + `appdata`
  seed) on the SFC tests. Never use `GLOBAL`; avoid `RESTRICTED_TO_CLASS` (it restarts Quarkus per class).
- Don't mock the DB when the test's purpose is to verify DB behavior, even though Mockito is faster — accuracy beats
  speed in those cases.

## Versions & dependency upgrades

- Every dependency version lives as a `version.<id>` property in the root [pom.xml](pom.xml). Add new ones the same way.
- Check out `README.md`, section "Updating dependencies" for how to update dependencies.
- Quarkus-coupled versions are marked with an XML comment; upgrade them together with the Quarkus platform, not independently.

## Authentication flow (so you know what you're looking at)

```
Request → JwtAuthenticationFilter (nonBlocking, event loop)
            → TokenHelper.processToken → Authentication (User + CatalogueId)
                ├── service token  → UserImpl built from JWT claims (no DB), no Catalogue
                ├── impersonated   → UserService.requireUserWithId (DB lookup by internal UserId), Catalogue from the `catalogue` claim
                └── normal user    → UserService.findOrCreateUserFromValidIdmId (DB lookup by IDM `sub`, profile created on first login), no Catalogue
         → SecurityContext and RequestCatalogue set
         → resource method (Uni-based ⇒ event loop, plain return ⇒ worker thread)
```

The `/tokenexchange` endpoint mints an impersonation JWT signed by us (see `JwtGenerationService`), naming the user and
the Catalogue the retailer serves them from; `TokenHelperImpl` recognises it by its key id and `isImpersonated(...)` and
takes the second branch above. A resource reads the Catalogue with `RequestCatalogue.currentCatalogue(crc)`, which is
empty for every token but those of the token exchange (a handoff token names none), and hands it to the services as a
`CatalogueId` parameter.

What a caller may do comes from its `User.getRoles()` (`RETAILER`, `CATALOGUE_SYNC`, `OPERATOR`), which `TokenHelperImpl`
maps from the Keycloak realm roles (`realm_access.roles`) of the first and third branches, through `IdmRealmRoles`;
impersonation tokens carry none. Whether the caller is a person (`User.isPerson()`, `TealHelixAuthorization.requirePerson`) is a separate question:
an operator is a person with a role. Check roles, never "is it a service account": every client of the realm gets a
service token.

The Ingestion (`catalogue`) does not use any of the above. quarkus-oidc verifies the IDM's access tokens before the
resources run, accepting only those whose audience contains `catalogue` (the realm's client scope `catalogue` adds it;
a Retailer's client needs it as a default scope). `CurrentUser.of(SecurityContext)` in `catalogue-jaxrs` turns the
token into a `User`: id = `sub`, roles through `IdmRealmRoles`, a person unless the token names a `client_id`. Its
tests run without an IDM (`%test.quarkus.oidc.tenant-enabled=false`) and stand in for tokens with `@TestSecurity` +
`@OidcSecurity`; `@WithCatalogueDbAndKeycloak` turns real token verification on.

The SPA fires several requests at once right after login, so a new Keycloak user's first requests race to create the
profile. The losers get `EntityAlreadyExistsException` from the DAO and read the winner's row back. Expect Hibernate to
log each lost insert as a WARN on `org.hibernate.orm.jdbc.error` (`SQLState: 23505`, `duplicate key ...
uq_th_user_profile__idm_id`). This is expected noise, not a bug; don't silence that logger, it also reports real
constraint errors. Avoiding it would need `INSERT ... ON CONFLICT DO NOTHING`, which the persistence abstraction can
issue only as native SQL (`ReactivePersistenceTxContext.createNativeUpdate`), outside the entity mapping.

## Data Objects Between Layers
Any data object shared internally between the DAO and service layers belongs in the `howibuy-services-model`
module (package `eu.tealhelix.howibuy.services.model.*`).
DAO interfaces in `howibuy-dao` may return these types directly. Do not place such carriers in the `howibuy-dao`
module itself.

Distinguish three homes for data types:
- **Core domain model** — types central to the domain (e.g. `Classification`) live in `tealhelix-architecture`,
  `howibuy-model`, package `eu.tealhelix.howibuy.v1.model`). These are the model the whole system is built around.
- **Service-interface return/parameter types** — types returned or accepted by a service interface (in
  `eu.tealhelix.howibuy.services.v1`) that are NOT part of the core model belong in `eu.tealhelix.howibuy.services.v1.types`.
  The `v1` package holds the service interfaces; `v1.types` holds the peripheral data types they exchange.
- **DAO↔service carriers** — internal, not exposed by any service interface: `howibuy-services-model` as above.
- **Types shared by both the DAO and a service interface** — a generic data type returned by a DAO *and* carried in a
  service-interface type can live in neither `services-model` (service-interfaces must not depend on it) nor `v1.types`
  (the DAO must not depend on service-interfaces). Put such a type in `tealhelix-common-types` (`eu.tealhelix.common.types`).
  Keep it generic — no feature-specific wording — since it sits in a foundational module.

## Log/exception messages
Try to place variable content of the message to be logged/used in an exception at the end of the message. E.g.,
instead of "Product ${id} not found", use "Product not found, id: ${id}" or similar. This way when we see a message in
the logs, we can search for it in the code more easily.
