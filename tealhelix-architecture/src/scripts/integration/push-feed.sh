#!/bin/bash

# Use this script to push a Feed to the Ingestion and wait until its Ingestion Runs finish. First authenticate as the
# Retailer's service account and obtain the access token:
# > SVC_ACCESS_TOKEN=`./keycloak-auth-service.sh -u the_client -p secret`
# > ./push-feed.sh -a $SVC_ACCESS_TOKEN --catalogue lime-fresh-gr -t SNAPSHOT -f lime-fresh-gr-snapshot.jsonl
# Without --catalogue the Feed is for every active Catalogue of the Retailer. The type is SNAPSHOT (the whole
# Catalogue), DELTA (some of its products, new or changed) or DELETION (products taken off sale).
# The script prints the Feed with its Ingestion Runs once none of them waits or is processing, and succeeds only if
# all of them are DONE. A HELD run waits for an operator to confirm or discard it.
#
# This script requires curl and jq.

INGESTION_URL="http://localhost:8380/api/catalogue/v1"
CATALOGUE_ID=
FEED_TYPE=
FEED_FILE=
CONTENT_TYPE=
INTERVAL=2
TIMEOUT=300

while [[ $# -gt 0 ]]; do
	case $1 in
		-s|--server-url)
			INGESTION_URL="$2"
			shift
			shift
			;;
		-a|--access-token)
			ACCESS_TOKEN="$2"
			shift
			shift
			;;
		--catalogue)
			CATALOGUE_ID="$2"
			shift
			shift
			;;
		-t|--type)
			FEED_TYPE="$2"
			shift
			shift
			;;
		-f|--file)
			FEED_FILE="$2"
			shift
			shift
			;;
		--content-type)
			CONTENT_TYPE="$2"
			shift
			shift
			;;
		--interval)
			INTERVAL="$2"
			shift
			shift
			;;
		--timeout)
			TIMEOUT="$2"
			shift
			shift
			;;
		*)
			echo "Unknown argument: $1"
			exit 2
			;;
	esac
done

if [[ -z "$ACCESS_TOKEN" ]]; then
	echo "Missing argument: -a|--access-token"
	exit 2
fi
if [[ -z "$FEED_TYPE" ]]; then
	echo "Missing argument: -t|--type"
	exit 2
fi
if [[ ! -f "$FEED_FILE" ]]; then
	echo "Missing argument or no such file: -f|--file"
	exit 2
fi

if [[ -z "$CONTENT_TYPE" ]]; then
	case "$FEED_FILE" in
		*.jsonl|*.ndjson) CONTENT_TYPE="application/x-ndjson" ;;
		*.csv) CONTENT_TYPE="text/csv" ;;
		*) CONTENT_TYPE="application/octet-stream" ;;
	esac
fi

FEEDS_URL="$INGESTION_URL/feeds"
if [[ -n "$CATALOGUE_ID" ]]; then
	FEEDS_URL="$FEEDS_URL/catalogues/$CATALOGUE_ID"
fi

RESPONSE=$(mktemp)
HEADERS=$(mktemp)
trap 'rm -f "$RESPONSE" "$HEADERS"' EXIT

HTTP_STATUS=$(curl -sS -o "$RESPONSE" -D "$HEADERS" -w '%{http_code}' -X POST "$FEEDS_URL?type=$FEED_TYPE" \
	--data-binary "@$FEED_FILE" \
	-H "Authorization: Bearer $ACCESS_TOKEN" \
	-H "Content-Type: $CONTENT_TYPE")

if [[ "$HTTP_STATUS" != "202" ]]; then
	echo "The Ingestion did not accept the Feed (HTTP $HTTP_STATUS): $(cat "$RESPONSE")" >&2
	exit 1
fi

FEED_URL=$(grep -i '^location:' "$HEADERS" | cut -d' ' -f2- | tr -d '\r')
echo "Feed accepted: $FEED_URL" >&2

DEADLINE=$((SECONDS + TIMEOUT))
while true; do
	HTTP_STATUS=$(curl -sS -o "$RESPONSE" -w '%{http_code}' "$FEED_URL" \
		-H "Authorization: Bearer $ACCESS_TOKEN" \
		-H "Accept: application/json")
	if [[ "$HTTP_STATUS" != "200" ]]; then
		echo "Could not read the Feed (HTTP $HTTP_STATUS): $(cat "$RESPONSE")" >&2
		exit 1
	fi
	UNFINISHED=$(jq '[.runs[] | select(.status == "RECEIVED" or .status == "PROCESSING")] | length' "$RESPONSE")
	if [[ "$UNFINISHED" = "0" ]]; then
		break
	fi
	if (( SECONDS >= DEADLINE )); then
		jq . "$RESPONSE"
		echo "Gave up waiting after $TIMEOUT seconds, Ingestion Runs not finished: $UNFINISHED" >&2
		exit 1
	fi
	echo "Ingestion Runs not finished: $UNFINISHED" >&2
	sleep "$INTERVAL"
done

jq . "$RESPONSE"

NOT_DONE=$(jq '[.runs[] | select(.status != "DONE")] | length' "$RESPONSE")
if [[ "$NOT_DONE" != "0" ]]; then
	echo "Ingestion Runs not DONE: $NOT_DONE" >&2
	exit 1
fi
