import assert from 'node:assert/strict';
import test from 'node:test';
import { waitForPublication } from './verify-static-publication.mjs';

const expectedDate = '2026-11-27';
const requestedAt = Date.parse('2026-11-26T18:20:00.000Z');
const generatedAt = '2026-11-26T18:22:00.000Z';
const correctSnapshot = {
    collectedDate: expectedDate, generatedAt, status: { latest_snapshot_date: expectedDate }
};

function run(responses) {
    let instant = requestedAt;
    const attempts = [];
    const verify = waitForPublication({
        siteUrl: 'https://toolpick.example',
        expectedDate,
        requestedAt,
        timeoutMs: 40,
        pollMs: 10,
        now: () => instant,
        pause: milliseconds => { instant += milliseconds; },
        request: (url, options) => {
            assert.equal(options.headers['Cache-Control'], 'no-cache');
            attempts.push(String(url));
            return responses[Math.min(attempts.length - 1, responses.length - 1)]();
        }
    });
    return { verify, attempts };
}

test('retries during deployment and verifies the new public snapshot', async () => {
    const { verify, attempts } = run([
        () => new Response(null, { status: 503 }),
        () => Response.json({ ...correctSnapshot, collectedDate: '2026-11-26' }),
        () => Response.json(correctSnapshot)
    ]);
    assert.deepEqual(await verify, { collectedDate: expectedDate, generatedAt });
    assert.deepEqual(attempts, [0, 10, 20].map(
        offset => 'https://toolpick.example/data/toolpick-snapshot.json?check=' + (requestedAt + offset)
    ));
});

test('an older publication from the same day does not satisfy a rerun', async () => {
    const { verify, attempts } = run([
        () => Response.json({ ...correctSnapshot, generatedAt: '2026-11-26T18:19:59.999Z' }),
        () => Response.json(correctSnapshot)
    ]);
    assert.equal((await verify).generatedAt, generatedAt);
    assert.equal(attempts.length, 2);
});

test('times out if the public status and collection dates do not match', async () => {
    const { verify, attempts } = run([
        () => Response.json({ ...correctSnapshot, status: { latest_snapshot_date: '2026-11-26' } })
    ]);
    await assert.rejects(verify, /제한 시간.*최근 확인 수집일: 2026-11-27/);
    assert.equal(attempts.length, 4);
});

test('reports the last observed collection date even if public requests then fail', async () => {
    const { verify } = run([
        () => Response.json({ collectedDate: '2026-11-26' }),
        () => { throw new Error('private upstream exception'); }
    ]);
    await assert.rejects(verify, error => {
        assert.match(error.message, /최근 확인 수집일: 2026-11-26.*응답을 읽을 수 없음/);
        assert.doesNotMatch(error.message, /private upstream exception/);
        return true;
    });
});
