import assert from 'node:assert/strict';
import { mkdtemp, readFile, readdir, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { basename, dirname, join, resolve } from 'node:path';
import test from 'node:test';

import { buildStaticSite } from './build-static-site.mjs';

const origin = 'https://toolpick.example';
const date = '2026-11-20';
const rank = {
    full_name: 'example/tool', category_slug: 'security', star_change: 24,
    start_date: '2026-11-13', end_date: date, end_stars: 124
};
const discovery = { latestDate: date, repositories: [{ fullName: 'example/new-tool', firstSeen: date, stars: 31 }] };
const publicStatus = {
    latest_snapshot_date: date, total_repositories: 15, latest_snapshot_count: 12,
    analysis_record_count: 13, pending_analysis_count: 3, unknown_count: 2, ranking_eligible_count: 1
};
const status = { ...publicStatus, stale_batch_count: 1, oldest_stale_batch_id: 27 };
const rankedDetail = {
    fullName: rank.full_name, categorySlug: rank.category_slug, latestDate: date,
    currentStars: rank.end_stars, startDate: rank.start_date, weeklyChange: rank.star_change,
    firstSeen: rank.start_date, summaryKo: '개발 도구 예시', htmlUrl: 'https://github.com/example/tool'
};
const discoveredDetail = {
    fullName: 'example/new-tool', latestDate: date, firstSeen: date, currentStars: 31,
    startDate: null, weeklyChange: null
};
const details = { [rankedDetail.fullName]: rankedDetail, [discoveredDetail.fullName]: discoveredDetail };

function api(overrides = {}) {
    return async url => {
        const { pathname, searchParams } = new URL(url);
        if (Object.hasOwn(overrides, pathname)) return overrides[pathname](searchParams);
        if (pathname === '/api/demo/status') return Response.json(status);
        if (pathname === '/api/demo/discovery') return Response.json(discovery);
        if (pathname === '/api/demo/repository') {
            const name = searchParams.get('name');
            return Object.hasOwn(details, name) ? Response.json(details[name]) : new Response(null, { status: 404 });
        }
        return Response.json(['/api/demo/rankings', '/api/demo/rankings/security'].includes(pathname) ? [rank] : []);
    };
}

async function directory(t) {
    const output = await mkdtemp(join(tmpdir(), 'toolpick-publish-test-'));
    assert.equal(dirname(output), resolve(tmpdir()));
    assert.match(basename(output), /^toolpick-publish-test-[a-zA-Z0-9]+$/);
    t.after(() => rm(output, { recursive: true, force: true }));
    return output;
}

test('publishes six static pages, dated repository details and only public status counts', async t => {
    const output = await directory(t);
    const request = api();
    const names = [];
    await buildStaticSite({ origin, output, request: url => {
        const parsed = new URL(url);
        if (parsed.pathname === '/api/demo/repository') names.push(parsed.searchParams.get('name'));
        return request(url);
    } });
    const published = JSON.parse(await readFile(join(output, 'data/toolpick-snapshot.json'), 'utf8'));
    assert.equal(published.collectedDate, date);
    assert.equal(new Date(published.generatedAt).toISOString(), published.generatedAt);
    assert.deepEqual(published.status, publicStatus);
    assert.deepEqual(published.rankings.all, [rank]);
    assert.deepEqual(published.rankings.security, [rank]);
    assert.deepEqual(published.rankings.data, []);
    assert.equal(Object.keys(published.rankings).length, 9);
    assert.deepEqual(published.discovery, discovery);
    assert.deepEqual(published.details, details);
    assert.deepEqual(names.sort(), Object.keys(details).sort());
    const home = await readFile(join(output, 'index.html'), 'utf8');
    assert.ok(home.includes('id="home-modes"'));
    assert.ok(home.includes('id="home-search"'));
    assert.ok(home.includes('id="home-search-results"'));
    for (const page of ['index.html', 'rankings.html', 'discovery.html', 'repository.html', 'status.html', 'mcp.html']) {
        const html = await readFile(join(output, page), 'utf8');
        assert.ok(html.includes('name="toolpick-archive-origin" content="' + origin + '"'));
        assert.ok(html.includes('href="/status.html"'));
        assert.ok(html.includes('href="/mcp.html"'));
        assert.ok(html.includes('pretendardvariable-dynamic-subset.min.css'));
    }
    const mcp = await readFile(join(output, 'mcp.html'), 'utf8');
    assert.ok(mcp.includes('https://toolpick-personal.onrender.com/public-mcp'));
    assert.ok(mcp.includes('toolpick_weekly_rankings'));
    assert.ok(mcp.includes('toolpick_repository_detail'));
    assert.ok(mcp.includes('No authentication'));
    assert.ok(mcp.includes('No sign-in'));
    assert.ok(mcp.includes('codex mcp add toolpick-public'));
    assert.ok(mcp.includes('claude mcp add --transport http --scope user toolpick-public'));
    assert.ok(!mcp.includes('TOOLPICK_REMOTE_MCP_TOKEN'));
    assert.ok(mcp.includes('1위 저장소의 한국어 요약'));
    assert.deepEqual((await readdir(output)).sort(), [
        'data', 'discovery.html', 'index.html', 'mcp.html', 'rankings.html', 'repository.html', 'status.html',
        'toolpick.css', 'toolpick.js'
    ]);
});

test('preserves the previous snapshot when a category response fails', async t => {
    const output = await directory(t);
    await buildStaticSite({ origin, output, request: api() });
    const published = join(output, 'data/toolpick-snapshot.json');
    const previous = await readFile(published, 'utf8');
    const request = api({
        '/api/demo/rankings/frontend': () => new Response('Starting up', { status: 503 })
    });
    await assert.rejects(buildStaticSite({ origin, output, request }), /frontend.*HTTP 503/);
    assert.equal(await readFile(published, 'utf8'), previous);
});

test('rejects dates that differ between the ranking and discovery data', async t => {
    const output = await directory(t);
    const request = api({
        '/api/demo/discovery': () => Response.json({ ...discovery, latestDate: '2026-11-19' })
    });
    await assert.rejects(buildStaticSite({ origin, output, request }), /does not match/);
    assert.deepEqual(await readdir(output), []);
});

test('rejects a snapshot when a published count changes without a change to the collection date', async t => {
    const output = await directory(t);
    let calls = 0;
    const request = api({
        '/api/demo/status': () => Response.json({
            ...status, unknown_count: status.unknown_count + calls++
        })
    });
    await assert.rejects(buildStaticSite({ origin, output, request }), /changed during publication/);
    assert.deepEqual(await readdir(output), []);
});

test('rejects a status response with a missing public count', async t => {
    const output = await directory(t);
    const request = api({
        '/api/demo/status': () => Response.json({ ...status, total_repositories: undefined })
    });
    await assert.rejects(buildStaticSite({ origin, output, request }), /incomplete collection status/);
    assert.deepEqual(await readdir(output), []);
});

test('preserves the previous publication when a detail has a different collection date', async t => {
    const output = await directory(t);
    await buildStaticSite({ origin, output, request: api() });
    const published = join(output, 'data/toolpick-snapshot.json');
    const previous = await readFile(published, 'utf8');
    const request = api({
        '/api/demo/repository': params => {
            const detail = details[params.get('name')];
            return Response.json({ ...detail, latestDate: '2026-11-19' });
        }
    });
    await assert.rejects(buildStaticSite({ origin, output, request }), /does not match the latest collection/);
    assert.equal(await readFile(published, 'utf8'), previous);
});

test('rejects a detail that disagrees with its ranking in the same collection', async t => {
    const output = await directory(t);
    const request = api({
        '/api/demo/repository': params => {
            const detail = details[params.get('name')];
            return Response.json(detail === rankedDetail ? { ...detail, currentStars: 125 } : detail);
        }
    });
    await assert.rejects(buildStaticSite({ origin, output, request }), /do not match the published lists/);
    assert.deepEqual(await readdir(output), []);
});
