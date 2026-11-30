#!/usr/bin/env node

// Use this script to push a Feed to the Ingestion and wait until its Ingestion Runs finish. First authenticate as the
// Retailer's service account and obtain the access token:
// > SVC_ACCESS_TOKEN=`./keycloak-auth-service.js -u the_client -p secret`
// > ./push-feed.js -a $SVC_ACCESS_TOKEN --catalogue lime-fresh-gr -t SNAPSHOT -f lime-fresh-gr-snapshot.jsonl
// Without --catalogue the Feed is for every active Catalogue of the Retailer. The type is SNAPSHOT (the whole
// Catalogue), DELTA (some of its products, new or changed) or DELETION (products taken off sale).
// The script prints the Feed with its Ingestion Runs once none of them waits or is processing, and succeeds only if
// all of them are DONE. A HELD run waits for an operator to confirm or discard it.
//
// This script requires only NodeJS (no external dependencies).

'use strict';

const fs = require('node:fs');
const http = require('node:http');
const https = require('node:https');

let ingestionUrl = 'http://localhost:8380/api/catalogue/v1';
let accessToken;
let catalogueId;
let feedType;
let feedFile;
let contentType;
let intervalSeconds = 2;
let timeoutSeconds = 300;

const argv = process.argv.slice(2);
for (let i = 0; i < argv.length; i++) {
	const arg = argv[i];
	switch (arg) {
		case '-s':
		case '--server-url':
			ingestionUrl = argv[++i];
			break;
		case '-a':
		case '--access-token':
			accessToken = argv[++i];
			break;
		case '--catalogue':
			catalogueId = argv[++i];
			break;
		case '-t':
		case '--type':
			feedType = argv[++i];
			break;
		case '-f':
		case '--file':
			feedFile = argv[++i];
			break;
		case '--content-type':
			contentType = argv[++i];
			break;
		case '--interval':
			intervalSeconds = Number(argv[++i]);
			break;
		case '--timeout':
			timeoutSeconds = Number(argv[++i]);
			break;
		default:
			console.error(`Unknown argument: ${arg}`);
			process.exit(2);
	}
}

if (!accessToken) {
	console.error('Missing argument: -a|--access-token');
	process.exit(2);
}
if (!feedType) {
	console.error('Missing argument: -t|--type');
	process.exit(2);
}
if (!feedFile || !fs.existsSync(feedFile)) {
	console.error('Missing argument or no such file: -f|--file');
	process.exit(2);
}

function contentTypeOf(file) {
	if (/\.(jsonl|ndjson)$/.test(file)) return 'application/x-ndjson';
	if (/\.csv$/.test(file)) return 'text/csv';
	return 'application/octet-stream';
}

// The body is a string, or a readable stream that is piped into the request.
function request(urlString, { method = 'GET', headers = {}, body } = {}) {
	return new Promise((resolve, reject) => {
		const url = new URL(urlString);
		const lib = url.protocol === 'https:' ? https : http;
		const req = lib.request(url, { method, headers }, (res) => {
			let data = '';
			res.setEncoding('utf8');
			res.on('data', (chunk) => { data += chunk; });
			res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, body: data }));
		});
		req.on('error', reject);
		if (body && typeof body.pipe === 'function') {
			body.on('error', reject);
			body.pipe(req);
			return;
		}
		if (body) {
			req.write(body);
		}
		req.end();
	});
}

function sleep(seconds) {
	return new Promise((resolve) => setTimeout(resolve, seconds * 1000));
}

async function readFeed(feedUrl) {
	const response = await request(feedUrl, {
		headers: {
			'Authorization': `Bearer ${accessToken}`,
			'Accept': 'application/json',
		},
	});
	if (response.status !== 200) {
		console.error(`Could not read the Feed (HTTP ${response.status}): ${response.body}`);
		process.exit(1);
	}
	return JSON.parse(response.body);
}

async function main() {
	const feedsUrl = catalogueId ? `${ingestionUrl}/feeds/catalogues/${encodeURIComponent(catalogueId)}` : `${ingestionUrl}/feeds`;

	const response = await request(`${feedsUrl}?type=${encodeURIComponent(feedType)}`, {
		method: 'POST',
		headers: {
			'Authorization': `Bearer ${accessToken}`,
			'Content-Type': contentType || contentTypeOf(feedFile),
			'Content-Length': fs.statSync(feedFile).size,
		},
		body: fs.createReadStream(feedFile),
	});

	if (response.status !== 202) {
		console.error(`The Ingestion did not accept the Feed (HTTP ${response.status}): ${response.body}`);
		process.exit(1);
	}

	const feedUrl = response.headers.location;
	console.error(`Feed accepted: ${feedUrl}`);

	const deadline = Date.now() + timeoutSeconds * 1000;
	let feed;
	for (;;) {
		feed = await readFeed(feedUrl);
		const unfinished = feed.runs.filter((run) => run.status === 'RECEIVED' || run.status === 'PROCESSING').length;
		if (unfinished === 0) {
			break;
		}
		if (Date.now() >= deadline) {
			console.log(JSON.stringify(feed, null, 2));
			console.error(`Gave up waiting after ${timeoutSeconds} seconds, Ingestion Runs not finished: ${unfinished}`);
			process.exit(1);
		}
		console.error(`Ingestion Runs not finished: ${unfinished}`);
		await sleep(intervalSeconds);
	}

	console.log(JSON.stringify(feed, null, 2));

	const notDone = feed.runs.filter((run) => run.status !== 'DONE').length;
	if (notDone !== 0) {
		console.error(`Ingestion Runs not DONE: ${notDone}`);
		process.exit(1);
	}
}

main().catch((err) => {
	console.error(err.message);
	process.exit(1);
});
