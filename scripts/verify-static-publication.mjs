import { appendFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import { pathToFileURL } from 'node:url';

const dateFormat = /^\d{4}-\d{2}-\d{2}$/;
const timestampFormat = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/;

export async function waitForPublication({
    siteUrl, expectedDate, requestedAt,
    timeoutMs = 7 * 60_000, pollMs = 15_000,
    request = fetch, now = Date.now, pause = wait
}) {
    const site = new URL(siteUrl);
    if (site.protocol !== 'https:' || site.username || site.password ||
        site.pathname !== '/' || site.search || site.hash) {
        throw new Error('공개 사이트 주소에 경로와 인증 정보가 없는 HTTPS 주소를 입력해 주세요.');
    }
    if (!dateFormat.test(expectedDate) || !Number.isSafeInteger(requestedAt) || requestedAt <= 0) {
        throw new Error('배치 수집일 또는 배포 요청 시각이 없습니다.');
    }

    const url = new URL('/data/toolpick-snapshot.json', site);
    const deadline = now() + timeoutMs;
    let lastDate;
    let lastResult = '응답 없음';
    let remaining = deadline - now();
    while (remaining > 0) {
        url.searchParams.set('check', String(now()));
        try {
            const response = await request(url, {
                headers: { Accept: 'application/json', 'Cache-Control': 'no-cache' },
                redirect: 'error',
                signal: AbortSignal.timeout(Math.min(10_000, remaining))
            });
            if (!response.ok) {
                lastResult = `HTTP ${response.status}`;
            } else {
                const snapshot = await response.json();
                const { collectedDate, generatedAt } = snapshot ?? {};
                if (dateFormat.test(collectedDate)) lastDate = collectedDate;
                if (collectedDate === expectedDate && snapshot.status?.latest_snapshot_date === expectedDate &&
                    timestampFormat.test(generatedAt) && Date.parse(generatedAt) >= requestedAt) {
                    return { collectedDate, generatedAt };
                }
                lastResult = '공개 게시본의 수집일, 현황 또는 생성 시각이 아직 일치하지 않음';
            }
        } catch {
            lastResult = '공개 게시본 응답을 읽을 수 없음';
        }
        remaining = deadline - now();
        if (remaining > 0) await pause(Math.min(pollMs, remaining));
        remaining = deadline - now();
    }
    throw new Error(`공개 게시를 제한 시간 안에 확인하지 못했습니다. 최근 확인 수집일: ${lastDate ?? '없음'}. 마지막 결과: ${lastResult}.`);
}

if (process.argv[1] && pathToFileURL(resolve(process.argv[1])).href === import.meta.url) {
    const { TOOLPICK_PUBLIC_SITE_URL, TOOLPICK_EXPECTED_DATE, TOOLPICK_DEPLOY_REQUESTED_AT,
        GITHUB_STEP_SUMMARY } = process.env;
    let result;
    try {
        const { collectedDate, generatedAt } = await waitForPublication({
            siteUrl: TOOLPICK_PUBLIC_SITE_URL,
            expectedDate: TOOLPICK_EXPECTED_DATE,
            requestedAt: Number(TOOLPICK_DEPLOY_REQUESTED_AT)
        });
        result = `공개 게시 확인 · 수집일 ${collectedDate} · 생성 시각 ${generatedAt}`;
    } catch (error) {
        const expected = dateFormat.test(TOOLPICK_EXPECTED_DATE) ? TOOLPICK_EXPECTED_DATE : '없음';
        result = `공개 게시 미확인 · 기대 수집일 ${expected} · ${error.message}`;
        process.exitCode = 1;
    }
    console.log(result);
    if (GITHUB_STEP_SUMMARY) {
        await appendFile(GITHUB_STEP_SUMMARY, `### ${process.exitCode ? '게시 지연 또는 실패' : '공개 게시 성공'}\n\n${result}\n`);
    }
}
