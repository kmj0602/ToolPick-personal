import { copyFile, mkdir, readFile, writeFile } from 'node:fs/promises';
import { join, resolve } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import { fileURLToPath, pathToFileURL } from 'node:url';

const defaultSource = fileURLToPath(new URL('../backend/src/main/resources/static/', import.meta.url));
const categories = ['all', 'ai-agent', 'dev-tools', 'frontend', 'backend', 'data', 'devops', 'security', 'productivity'];
const snapshotPath = 'data/toolpick-snapshot.json';
const dateFormat = /^\d{4}-\d{2}-\d{2}$/;
const detailFetchBatchSize = 4;
const publicStatusCounts = [
    'total_repositories', 'latest_snapshot_count', 'analysis_record_count',
    'pending_analysis_count', 'unknown_count', 'ranking_eligible_count'
];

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
        publicStatusCounts.some(key => !Number.isSafeInteger(status[key]) || status[key] < 0) ||
        status.latest_snapshot_count < 1) {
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

async function collectDetails(origin, request, collectedDate, rankingRows, discoveries) {
    const names = [...new Set([
        ...rankingRows.map(row => row.full_name),
        ...discoveries.map(item => item.fullName)
    ])];
    const entries = [];
    for (let offset = 0; offset < names.length; offset += detailFetchBatchSize) {
        const group = await Promise.all(names.slice(offset, offset + detailFetchBatchSize).map(async name => {
            const detail = await fetchJson(origin, '/api/demo/repository?name=' + encodeURIComponent(name),
                request, 20_000);
            if (detail?.fullName !== name || detail.latestDate !== collectedDate ||
                !Number.isInteger(detail.currentStars) || detail.currentStars < 0) {
                throw new Error(`The repository detail for ${name} does not match the latest collection.`);
            }
            return [name, detail];
        }));
        entries.push(...group);
    }

    const details = Object.fromEntries(entries);
    const rankChanged = rankingRows.some(row => {
        const detail = details[row.full_name];
        return detail.startDate !== row.start_date || detail.weeklyChange !== row.star_change ||
            detail.currentStars !== row.end_stars || detail.categorySlug !== row.category_slug;
    });
    const discoveryChanged = discoveries.some(item => {
        const detail = details[item.fullName];
        return detail.firstSeen !== item.firstSeen || detail.currentStars !== item.stars;
    });
    if (rankChanged || discoveryChanged) {
        throw new Error('The repository details do not match the published lists.');
    }
    return details;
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
    const details = await collectDetails(origin, request, collectedDate,
        Object.values(rankings).flat(), discovery.repositories);
    const endStatus = await fetchJson(origin, '/api/demo/status', request, 20_000);
    validateStatus(endStatus);
    const statusKeys = ['latest_snapshot_date', ...publicStatusCounts];
    if (statusKeys.some(key => status[key] !== endStatus[key]) ||
        rankings.all.length !== Math.min(status.ranking_eligible_count, 10)) {
        throw new Error('The collection changed during publication. Try again after the batch completes.');
    }
    return {
        collectedDate, generatedAt: new Date().toISOString(), discovery, rankings, details,
        status: Object.fromEntries(statusKeys.map(key => [key, status[key]]))
    };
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
    for (const file of ['index.html', 'rankings.html', 'discovery.html', 'repository.html', 'status.html', 'mcp.html']) {
        const html = await readFile(join(source, file), 'utf8');
        const published = html.replace('</head>', `    <meta name="toolpick-archive-origin" content="${origin}">\n</head>`);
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
