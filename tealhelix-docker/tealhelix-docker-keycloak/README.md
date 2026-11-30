# TealHelix Keycloak

This project builds the Docker image for the Keycloak IDM of TealHelix.

> **NOTE/WARNING:** As of the date of this writing, the Docker images are for development purposes only!

## Building


## Configuring


## Recreating the dev Realm

Login as user `admin`/`admin`. (Credentials configured in `tealhelix-docker/tealhelix-docker-keycloak/src/main/docker/Dockerfile`,
`KC_BOOTSTRAP_ADMIN_USERNAME`, `KC_BOOTSTRAP_ADMIN_PASSWORD`).

### Create the Realm

Create a new enabled realm, "tealhelix". Configure:

- Realm Settings:
	- General
		- Display name: "TealHelix"
		- Save
	- Login
		- User registration, Forgot password, Remember me: On
		- Email as username, Login with email: On
		- Verify email: **should be On, TODO**
	- Events: **TODO, for when we implement the user management events**
    - Sessions: Make sure "Offline session settings" → "Offline Session Idle" is set to something like 30 Days
	- User profile:
		- Row `firstName` → Edit → "Required field": No → Save
		- Row `lastName`, the same

### Create the realm roles

The services of TealHelix decide what a caller may do from its realm roles. Go to Manage → Realm roles in the left
menu, and create each of these with "Create role":

- `retailer`: a retailer, which pushes its feeds and acts for the users it sends over
- `catalogue-sync`: the Catalogue Sync, which carries the catalogue changes from the Ingestion to HowiBuy
- `operator`: an operator, who looks after the ingestion of the feeds

### Create the client scope of the Ingestion

The Ingestion of Retailer Catalogues accepts only the access tokens meant for it, those whose audience contains
`catalogue`. Go to Manage → Client scopes in the left menu, press "Create client scope":

- Name: `catalogue`
- Description: Makes the access token one meant for the Ingestion of Retailer Catalogues
- Type: None
- Display on consent screen: Off
- Include in token scope: On
- Save

In its "Mappers" tab, "Configure a new mapper" → "Audience":

- Name: `catalogue audience`
- Included Client Audience: leave empty
- Included Custom Audience: `catalogue`
- Add to ID token: Off
- Add to access token: On
- Save

Every client that calls the Ingestion gets this scope, as described for each client below.

### Create a client for HowiBuy

Create a new client in the Realm:

- General settings:
	- Client type: OpenID Connect
	- Client ID: howibuy
	- Name: HowiBuy
- Capability config:
	- Client authentication: Off
	- Authorization: Off
	- Authentication flow: Check *only* "Standard flow"
	- Require PKCE: On
	- PKCE Method: S256
- Login settings:
	- Valid redirect URIs:
		- `http://localhost:8180/howibuy/` (also specified in `keycloak-auth.sh`)
		- http://localhost:5175/*
		- **TODO**
	- Valid post logout redirect URIs:
		- A plain plus sign: `+`
		- **TODO**
	- Web origins:
		- A plain plus sign: `+`
		- **TODO**
- Save & finish the new client wizard

In the "Client scopes" tab, "Add client scope" → `catalogue` → Add → Optional, so that an operator can ask for a token
for the Ingestion (`keycloak-auth.sh` does).

### Create a client for Claims Buster

Create a new client in the Realm:

- General settings:
	- Client type: OpenID Connect
	- Client ID: claimsbuster
	- Name: Claims Buster
- Capability config:
	- Client authentication: Off
	- Authorization: Off
	- Authentication flow: Check *only* "Standard flow"
- Login settings:
	- Root URL: **TODO**
	- Home URL: **TODO**
	- Valid redirect URIs:
		- `http://localhost:8100/authcallback` (**TODO**: also adjust `keycloak-auth.sh`)
		- **TODO (if we need any more)**
	- Valid post logout redirect URIs:
		- `http://localhost:8100/endsession`
		- **TODO (if we need any more)**
	- Web origins:
		- `http://localhost:8100`
		- **TODO (if we need any more)**
- Save & finish the new client wizard
- Advanced tab, Advanced settings, "Proof Key for Code Exchange Code Challenge Method": S256

### Create the test client

Create a new client in the Realm, for our fictional retailer used for testing and demos:

- General settings:
	- Client type: OpenID Connect
	- Client ID: `lime_fresh`
	- Name: Lime Fresh
- Capability config:
	- Client authentication: On (because this is intended to be a service account)
	- Authorization: Off
	- Authentication flow: Check *only* "Service accounts roles"
- Login settings (leave blank, as long as this is not intended to be used by people)
- Save & finish the new client wizard

In the client details view, go to the "Credentials" tab:

- Client Authenticator: Client Id and Secret
- Client Secret: it is `GrZ4Vd8xWAthuLFOXe1tlYvAtXo8INv1` for the test client

In the "Service accounts roles" tab, "Assign role" → Filter by realm roles → `retailer`.

In the "Client scopes" tab, "Add client scope" → `catalogue` → Add → Default. Every Retailer's client needs it to push
its Feeds; without it the Ingestion answers `401`.

**TODO:** Advanced tab → "Advanced settings", set timeouts.

Now you should be able to use the `keycloak-auth-service.sh` script under
`tealhelix-architecture/src/scripts/integration/` to test the client:

```bash
./keycloak-auth-service.sh -u lime_fresh -p GrZ4Vd8xWAthuLFOXe1tlYvAtXo8INv1
```

**DON'T FORGET** to create every Retailer in both databases, HowiBuy's and the Ingestion's. The `dev` Liquibase context
seeds the test client and Rimi with the ids of this realm's service accounts; any other database or Retailer needs the
rows by hand. The Retailer's id is the id of its service account, the `sub` of its token, not the id of the client:

```bash
# to find the UUID run the following and keep the `sub` value
./keycloak-auth-service.sh -u lime_fresh -p GrZ4Vd8xWAthuLFOXe1tlYvAtXo8INv1 --decoded
```

In HowiBuy's database, the Retailer and each of its Catalogues. `classification_language` is the language whose
Classification Attempt wins when the attempts of a product disagree; `null` orders them by language code alone:

```sql
INSERT INTO th_retailer (id, name, classification_language) VALUES ('...uuid...', 'Lime Fresh', 'el');
INSERT INTO th_catalogue (id, retailer_id, country, primary_language) VALUES ('lime-fresh-gr', '...uuid...', 'GR', 'el');
```

In the Ingestion's database (schema `th_catalogue`), the same Retailer and Catalogues. The Catalogue ids are identical
in both databases, and are what the Retailer sends as `catalogueId`. `adapter` names the reader of the Retailer's Feeds,
`jsonl` or `rimi`; another format needs an adapter of its own:

```sql
INSERT INTO in_retailer (id, name) VALUES ('...uuid...', 'Lime Fresh');
INSERT INTO in_catalogue (id, retailer_id, country, primary_language, accepted_languages, adapter)
    VALUES ('lime-fresh-gr', '...uuid...', 'GR', 'el', '{el,en}', 'jsonl');
```

Insert HowiBuy's rows before the Retailer's first Feed is synced. HowiBuy refuses the Product Changes of a Retailer or
a Catalogue it does not know, and the Catalogue Sync stops at them, holding up the changes of every Retailer, until the
rows are in and it runs again.

### Create the Rimi client

Create a new client in the Realm, for the retailer Rimi, the same way as the test client above, with:

- Client ID: `rimi`
- Name: Rimi
- Client Secret: it is `MYdmkmLCjjpORKTkgq2bPOoUu1pxJii9` for the dev Realm

Its service account's id is `67d09ebd-14f9-444b-aaca-3bb3824d3fb0`, which the `dev` Liquibase context seeds as Rimi
in both databases, with its Catalogues `rimi-lt`, `rimi-ee` and `rimi-lv`.

### Create the Catalogue Sync client

Create a new client in the Realm, for the Catalogue Sync, the same way as the test client above, with:

- Client ID: `catalogue-sync`
- Name: Catalogue Sync
- Client Secret: it is `7poZpd5n2Abtu7LKcB0MoAWLHBUnhQzU` for the dev Realm
- "Service accounts roles" tab: the realm role `catalogue-sync`

It is no retailer, so it needs no row in the database.

### Create some test users

Go to Manage → Users in the left menu, press "Create new user"

- Email verified: On
- General
	- Email: bob@krusty-krab.com
	- First name: Bob
	- Last name: Squarepants
- Create
- Role mapping → Assign Role → Filter by realm roles (dropdown, top-left of the popup) → `offline_access`
  and `operator`

The ID is `72fa53e0-50a9-4bc7-b6ae-07ebe1e28a2d`. Go to the "Credentials" tab, "Set password" to `bob`. Make sure
"Temporary" is Off and press "Save".

Test:

```bash
./keycloak-auth.sh -u bob@krusty-krab.com -p bob
```

### Export the configuration

Exporting from the UI does not include users in the export file; you have to use the CLI:

```bash
docker exec -it tealhelix-keycloak-1 bash
# in the container
/opt/keycloak/bin/kc.sh export --dir /opt/keycloak/data/import --users realm_file --realm tealhelix
exit # return to host
# in the host
docker cp tealhelix-keycloak-1:/opt/keycloak/data/import/tealhelix-realm.json tealhelix-docker/tealhelix-docker-keycloak/src/main/docker/
```
