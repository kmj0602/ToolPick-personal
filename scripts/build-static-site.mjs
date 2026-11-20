import { copyFile, mkdir, readFile, writeFile } from 'node:fs/promises';
import { join, resolve } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import { fileURLToPath, pathToFileURL } from 'node:url';

const defaultSource = fileURLToPath(new URL('../backend/src/main/resources/static/', import.meta.url));
const categories = ['all', 'ai-agent', 'dev-tools', 'frontend', 'backend', 'data', 'devops', 'security', 'productivity'];
const snapshotPath = 'data/toolpick-snapshot.json';
const dateFormat = /^\d{4}-\d{2}-\d{2}$/;

function apiOrigin(value) {
    const url = new URL(value);
    const localFixture = url.protocol === 'http:' && url.hostname === '127.0.0.1';
    if ((!localFixture && url.protocol !== 'https:') || url.username || url.password ||
        url.pathname !== '/' || url.search || url.hash) {
        throw new Error('Use an HTTPS origin without a path or credentials as TOOLPICK_SNAPSHOT_ORIGIN.');
    }
    return url.origin;
}

async function fetchJson(origin, path, request, timeout) {
    const response = await request(origin + path, {
        headers: { Accept: 'application/json' },
        redirect: 'error',
        signal: AbortSignal.timeout(timeout)
    });
    if (!response.ok || !response.headers.get('content-type')?.includes('application/json')) {
        throw new Error(`Expected JSON for ${path}, received HTTP ${response.status}.`);
    }
    return response.json();
}

function validateStatus(status) {
    if (typeof status?.latest_snapshot_date !== 'string' || !dateFormat.test(status.latest_snapshot_date) ||
        !Number.isInteger(status.latest_snapshot_count) || status.latest_snapshot_count < 1 ||
        !Number.isInteger(status.ranking_eligible_count) || status.ranking_eligible_count < 0) {
        throw new Error('ToolPick returned an incomplete collection status.');
    }
}

async function waitForStatus(origin, request) {
    for (let attempt = 1; attempt <= 3; attempt++) {
        try {
            return await fetchJson(origin, '/api/demo/status', request, 65_000);
        } catch (error) {
            if (attempt === 3) throw error;
            console.log(`Waiting for the public ToolPick API (attempt ${attempt}/3).`);
            await wait(7_000);
        }
    }
}

async function collectSnapshot(origin, request) {
    const status = await waitForStatus(origin, request);
    validateStatus(status);
    const collectedDate = status.latest_snapshot_date;
    const discovery = await fetchJson(origin, '/api/demo/discovery', request, 20_000);
    if (discovery?.latestDate !== collectedDate || !Array.isArray(discovery.repositories) ||
        discovery.repositories.length > 10 || discovery.repositories.some(item =>
            typeof item?.fullName !== 'string' || !Number.isInteger(item.stars) ||
            typeof item.firstSeen !== 'string' || !dateFormat.test(item.firstSeen))) {
        throw new Error('The discovery list does not match the latest collection.');
    }

    const rankings = {};
    for (const category of categories) {
        const path = '/api/demo/rankings' + (category === 'all' ? '' : '/' + category);
        const rows = await fetchJson(origin, path, request, 20_000);
        if (!Array.isArray(rows) || rows.length > 10 || rows.some(row =>
            typeof row?.full_name !== 'string' || row.end_date !== collectedDate ||
            !Number.isInteger(row.star_change) || row.star_change <= 0 ||
            (category !== 'all' && row.category_slug !== category))) {
            throw new Error(`The ${category} ranking does not match the latest collection.`);
        }
        rankings[category] = rows;
    }
    const endStatus = await fetchJson(origin, '/api/demo/status', request, 20_000);
    validateStatus(endStatus);
    if (['latest_snapshot_date', 'latest_snapshot_count', 'ranking_eligible_count',
        'analysis_record_count', 'pending_analysis_count'].some(key => status[key] !== endStatus[key]) ||
        rankings.all.length !== Math.min(status.ranking_eligible_count, 10)) {
        throw new Error('The collection changed during publication. Try again after the batch completes.');
    }
    return { collectedDate, discovery, rankings };
}

export async function buildStaticSite({
    source = defaultSource,
    output = resolve('static-site'),
    origin: inputOrigin,
    request = fetch
}) {
    const origin = apiOrigin(inputOrigin);
    const snapshot = await collectSnapshot(origin, request);
    await mkdir(join(output, 'data'), { recursive: true });
    for (const file of ['index.html', 'rankings.html', 'discovery.html']) {
        const html = await readFile(join(source, file), 'utf8');
        const published = html
            .replace('</head>', `    <meta name="toolpick-archive-origin" content="${origin}">\n</head>`)
            .replaceAll('href="/status.html"', `href="${origin}/status.html"`);
        await writeFile(join(output, file), published);
    }
    for (const file of ['toolpick.css', 'toolpick.js']) {
        await copyFile(join(source, file), join(output, file));
    }
    await writeFile(join(output, snapshotPath), JSON.stringify(snapshot));
    return snapshot;
}

if (process.argv[1] && pathToFileURL(resolve(process.argv[1])).href === import.meta.url) {
    try {
        const snapshot = await buildStaticSite({ origin: process.env.TOOLPICK_SNAPSHOT_ORIGIN });
        console.log(`Prepared ToolPick snapshot for ${snapshot.collectedDate}.`);
    } catch (error) {
        console.error('Static build failed:', error.message);
        process.exitCode = 1;
    }
}
