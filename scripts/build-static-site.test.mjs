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
    start_date: '2026-11-13', end_date: date
};
const discovery = { latestDate: date, repositories: [{ fullName: 'example/new-tool', firstSeen: date, stars: 31 }] };
const status = { latest_snapshot_date: date, latest_snapshot_count: 12, ranking_eligible_count: 1 };

function api(overrides = {}) {
    return async url => {
        const { pathname } = new URL(url);
        if (Object.hasOwn(overrides, pathname)) return overrides[pathname]();
        if (pathname === '/api/demo/status') return Response.json(status);
        if (pathname === '/api/demo/discovery') return Response.json(discovery);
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

test('publishes only the three static pages and a dated snapshot with all categories', async t => {
    const output = await directory(t);
    await buildStaticSite({ origin, output, request: api() });
    const published = JSON.parse(await readFile(join(output, 'data/toolpick-snapshot.json'), 'utf8'));
    assert.equal(published.collectedDate, date);
    assert.deepEqual(published.rankings.all, [rank]);
    assert.deepEqual(published.rankings.security, [rank]);
    assert.deepEqual(published.rankings.data, []);
    assert.equal(Object.keys(published.rankings).length, 9);
    assert.deepEqual(published.discovery, discovery);
    for (const page of ['index.html', 'rankings.html', 'discovery.html']) {
        const html = await readFile(join(output, page), 'utf8');
        assert.ok(html.includes('name="toolpick-archive-origin" content="' + origin + '"'));
        assert.ok(html.includes('href="' + origin + '/status.html"'));
    }
    assert.deepEqual((await readdir(output)).sort(), [
        'data', 'discovery.html', 'index.html', 'rankings.html', 'toolpick.css', 'toolpick.js'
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
