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
const status = { latest_snapshot_date: date, latest_snapshot_count: 12, ranking_eligible_count: 1 };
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

test('publishes four static pages and dated details for each distinct listed repository', async t => {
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
    assert.deepEqual(published.rankings.all, [rank]);
    assert.deepEqual(published.rankings.security, [rank]);
    assert.deepEqual(published.rankings.data, []);
    assert.equal(Object.keys(published.rankings).length, 9);
    assert.deepEqual(published.discovery, discovery);
    assert.deepEqual(published.details, details);
    assert.deepEqual(names.sort(), Object.keys(details).sort());
    for (const page of ['index.html', 'rankings.html', 'discovery.html', 'repository.html']) {
        const html = await readFile(join(output, page), 'utf8');
        assert.ok(html.includes('name="toolpick-archive-origin" content="' + origin + '"'));
        assert.ok(html.includes('href="' + origin + '/status.html"'));
    }
    assert.deepEqual((await readdir(output)).sort(), [
        'data', 'discovery.html', 'index.html', 'rankings.html', 'repository.html', 'toolpick.css', 'toolpick.js'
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

test('rejects a snapshot that changes during the publish build', async t => {
    const output = await directory(t);
    let calls = 0;
    const request = api({
        '/api/demo/status': () => Response.json({
            ...status, latest_snapshot_count: status.latest_snapshot_count + calls++
        })
    });
    await assert.rejects(buildStaticSite({ origin, output, request }), /changed during publication/);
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
