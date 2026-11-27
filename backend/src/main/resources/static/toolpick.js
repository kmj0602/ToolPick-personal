'use strict';
const $=id=>document.getElementById(id);
const categories = [
    ['all', '전체'],
    ['ai-agent', 'AI · 에이전트'],
    ['dev-tools', '개발 도구'],
    ['frontend', '프론트엔드'],
    ['backend', '백엔드'],
    ['data', '데이터'],
    ['devops', '데브옵스'],
    ['security', '보안'],
    ['productivity', '생산성']
];
const labels=Object.fromEntries(categories);
const snapshotOrigin = document.querySelector('meta[name="toolpick-archive-origin"]')?.content;
let snapshotRequest;
const topicDescriptions = {
    'ai-agent': 'AI 에이전트와 모델을 연결하는 도구',
    'dev-tools': '코드 작성, 테스트, 빌드를 돕는 도구',
    frontend: '웹 화면과 사용자 인터페이스를 만드는 도구',
    backend: '서버와 API를 만드는 도구',
    data: '데이터 처리, 분석, 시각화를 돕는 도구',
    devops: '배포, 인프라 관리, 모니터링을 돕는 도구',
    security: '취약점 점검과 보안 검사를 돕는 도구',
    productivity: '반복 작업을 줄이고 작업 흐름을 정리하는 도구'
};
const fmt=n=>n===null||n===undefined?'정보 없음':Number(n).toLocaleString('ko-KR');
function node(tag,cls,text) {
    const e=document.createElement(tag);
    if(cls)e.className=cls;
    if(text!==undefined)e.textContent=text;
    return e;
}
function safeGitHub(raw) {
    try {
        const u=new URL(raw);
        return u.protocol==='https:'&&u.hostname.toLowerCase()==='github.com'&&!u.username&&!u.password&&!u.port?u.href:null;
    } catch {
        return null;
    }
}
async function getJSON(url) {
    if (snapshotOrigin) {
        const snapshot = await getSnapshot();
        if (url === '/api/demo/discovery') return snapshot.discovery;
        const rankingPath = '/api/demo/rankings';
        if (url === rankingPath) return snapshot.rankings.all;
        if (url.startsWith(rankingPath + '/')) {
            const category = url.slice(rankingPath.length + 1);
            if (Object.hasOwn(snapshot.rankings, category)) return snapshot.rankings[category];
        }
        throw new Error('Unsupported snapshot request');
    }
    return fetchJSON(url);
}
async function fetchJSON(url) {
    const r=await fetch(url, {
        headers: {
            Accept:'application/json'
        }
    });
    if(!r.ok)throw new Error('HTTP '+r.status);
    return r.json();
}
function getSnapshot() {
    snapshotRequest ??= fetchJSON('/data/toolpick-snapshot.json').catch(error => {
        snapshotRequest = undefined;
        throw error;
    });
    return snapshotRequest;
}
function detailURL(name, from, { category, searchQuery } = {}) {
    const params = new URLSearchParams({ name, from });
    if (category && category !== 'all') params.set('category', category);
    if (searchQuery) params.set('q', searchQuery);
    return '/repository.html?' + params;
}
function cleanSearchQuery(value) {
    return (value ?? '').trim().slice(0, 200);
}
function todayKST() {
    const parts=new Intl.DateTimeFormat('en-CA', {
        timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit'
    }).formatToParts(new Date());
    const o=Object.fromEntries(parts.map(x=>[x.type,x.value]));
    return `${o.year}-${o.month}-${o.day}`;
}
function minus7(s) {
    const d=new Date(s+'T00:00:00Z');
    d.setUTCDate(d.getUTCDate()-7);
    return d.toISOString().slice(0,10);
}
async function status() {
    try {
        const d=await getJSON('/api/demo/discovery');
        if(!d.latestDate) {
            $('period').textContent='수집 기록이 없습니다.';
            return;
        }
        $('period').textContent=`기준: ${minus7(d.latestDate)} ~ ${d.latestDate} · 마지막 수집일 ${d.latestDate}`;
        if(d.latestDate<todayKST()) {
            $('stale').hidden=false;
            $('stale').textContent=snapshotOrigin ? '이전 게시본을 표시하고 있습니다' : '오늘 수집 기록이 아직 없습니다';
        }
    } catch {
        $('period').textContent='수집일을 확인하지 못했습니다.';
    }
}
async function ranking() {
    const selected = new URLSearchParams(location.search).get('category');
    let rows=[], category=Object.hasOwn(labels, selected) ? selected : 'all', requestId=0;
    const filters=$('filters'),list=$('list'),msg=$('message');
    function drawFilters() {
        filters.replaceChildren();
        for(const [slug,label] of categories) {
            const b=node('button','filter',label);
            b.type='button';
            b.setAttribute('aria-pressed',String(category===slug));
            b.addEventListener('click',()=> {
                category = slug;
                $('search').value = '';
                drawFilters();
                load();
            });
            filters.append(b);
        }
    }
    function render() {
        const q=$('search').value.trim().toLocaleLowerCase();
        const filtered=rows.map((item, i) => ({ item, i })).filter(({ item }) =>[item.full_name,item.summary_ko,labels[item.category_slug]].some(v=>String(v||'').toLocaleLowerCase().includes(q)));
        list.replaceChildren();
        msg.textContent=filtered.length?'':(rows.length?'현재 목록에서 검색 결과가 없습니다.':'표시할 주간 순위가 없습니다. 7일 전 기록과 AI 분석 결과를 확인해 주세요.');
        msg.hidden=filtered.length>0;
        for (const { item, i } of filtered) {
            const li=node('li');
            const a=node('a','row');
            a.href=detailURL(item.full_name, 'ranking', { category });
            const rank=node('span','rank',String(i+1).padStart(2,'0'));
            const body=node('div');
            body.append(node('div','name',item.full_name),node('p','description',item.summary_ko||'한국어 요약이 없습니다.'),node('div','meta',labels[item.category_slug]||item.category_slug||'미분류'),node('span','row-action','상세 보기 →'));
            const value=node('span','value',`+${fmt(item.star_change)}`);
            value.append(node('small','','7일 스타 순변화'));
            a.append(rank,body,value);
            li.append(a);
            list.append(li);
        }
    }
    async function load() {
        const id=++requestId;
        rows=[];
        list.replaceChildren();
        msg.hidden=false;
        msg.textContent='순위를 불러오는 중입니다.';
        $('title').textContent=category==='all'?'전체 주간 순위':`${labels[category]} 주간 순위`;
        try {
            const path=category==='all'?'/api/demo/rankings':'/api/demo/rankings/'+encodeURIComponent(category);
            const data=await getJSON(path);
            if(id!==requestId)return;
            if(!Array.isArray(data))throw new Error('Invalid response');
            rows=data;
            render();
        } catch(e) {
            if(id===requestId)msg.textContent=snapshotOrigin
                ? '게시된 순위를 불러오지 못했습니다. 새로고침해 다시 시도해 주세요.'
                : '순위를 불러오지 못했습니다. 서버와 DB 연결을 확인해 주세요.';
        }
    }
    $('search').addEventListener('input',render);
    drawFilters();
    load();
}
function publishedSearch() {
    const form = $('home-search');
    const input = $('home-query');
    const button = $('home-search-submit');
    const message = $('home-search-status');
    const answer = $('search-answer');
    const results = $('home-search-results');
    const date = $('home-snapshot-date');
    const normalize = value => value.normalize('NFKC').toLowerCase();

    async function render(query, focusResults = false) {
        answer.hidden = true;
        results.replaceChildren();
        message.textContent = '';
        if (!query) return;

        button.disabled = true;
        message.textContent = '게시된 저장소를 검색하는 중입니다.';
        try {
            const { details, collectedDate } = await getSnapshot();
            date.textContent = '마지막 수집일 ' + collectedDate;
            const normalized = normalize(query);
            const terms = normalized.split(/\s+/);
            const matches = Object.values(details).map(detail => {
                const name = normalize(detail.fullName);
                const text = name + ' ' + normalize(detail.summaryKo ?? '');
                const priority = name === normalized ? 0 : name.includes(normalized) ? 1 : 2;
                return { detail, text, priority };
            }).filter(({ text }) => terms.every(term => text.includes(term)))
                .sort((a, b) => a.priority - b.priority || a.detail.fullName.localeCompare(b.detail.fullName));

            message.textContent = '';
            $('home-search-count').textContent = matches.length
                ? fmt(matches.length) + '개 저장소'
                : '검색 결과가 없습니다. 다른 저장소 이름이나 키워드를 입력해 보세요.';
            results.hidden = matches.length === 0;
            for (const { detail } of matches) {
                const row = node('li');
                const link = node('a', 'row discovery-row');
                link.href = detailURL(detail.fullName, 'search', { searchQuery: query });
                const body = node('div');
                body.append(
                    node('div', 'name', detail.fullName),
                    node('div', 'meta', labels[detail.categorySlug] || '미분류'),
                    node('p', 'description', detail.summaryKo || '한국어 요약이 없습니다.')
                );
                const action = node('span', 'row-action', '상세 보기 →');
                action.setAttribute('aria-hidden', 'true');
                link.append(body, action);
                row.append(link);
                results.append(row);
            }
            answer.hidden = false;
            if (focusResults || location.hash === '#search-answer') {
                $('search-answer-title').focus({ preventScroll: true });
                answer.scrollIntoView({ block: 'nearest' });
            }
        } catch {
            message.textContent = '게시된 저장소를 불러오지 못했습니다. 다시 검색해 주세요.';
        } finally {
            button.disabled = false;
        }
    }

    form.hidden = false;
    date.hidden = false;
    getSnapshot().then(({ collectedDate }) => {
        date.textContent = '마지막 수집일 ' + collectedDate;
    }).catch(() => {
        date.textContent = '게시된 수집일을 확인하지 못했습니다.';
    });
    form.addEventListener('submit', event => {
        event.preventDefault();
        if (button.disabled) return;
        const query = cleanSearchQuery(input.value);
        input.value = query;
        const url = query ? '/?' + new URLSearchParams({ q: query }) : '/';
        history.replaceState(null, '', url);
        render(query, true);
    });
    input.value = cleanSearchQuery(new URLSearchParams(location.search).get('q'));
    render(input.value);
}

async function rankingQuestions() {
    const endpoint = snapshotOrigin ? snapshotOrigin + '/api/public/ranking-intent' : '/api/demo/ranking-questions';
    const form = $('ask-form');
    const input = $('ask-question');
    const button = $('ask-submit');
    const message = $('ask-status');
    const results = $('ask-results');
    const answer = $('ask-answer');
    const errors = {
        400: '질문을 1자 이상 200자 이하로 입력해 주세요.',
        422: 'ToolPick의 주간 순위에 대해 질문해 주세요. 예를 들어 “이번 주 보안 도구 순위는?”이라고 물어볼 수 있습니다.',
        429: 'AI 질문이 일시적으로 많습니다. 잠시 후 다시 물어보거나 개발 도구 검색을 이용해 주세요.',
        503: '현재 AI 질문을 사용할 수 없습니다. 전체 주간 순위에서 도구를 살펴보세요.'
    };
    const retryMessage = '순위를 가져오지 못했습니다. 잠시 뒤 다시 질문해 주세요.';
    let pending = false;
    let openDetails = null;
    const showTopics = () => {
        const topicList = $('topic-list');
        const preview = $('topic-preview');
        let selected = null;
        const showPreview = slug => {
            const active = slug || selected;
            $('topic-name').textContent = active ? labels[active] : '카테고리 미리보기';
            $('topic-description').textContent = active ? topicDescriptions[active]
                : '카테고리에 마우스를 올리거나 선택해 보세요.';
            preview.classList.toggle('has-topic', Boolean(active));
        };
        for (const [slug, label] of categories) {
            if (!Object.hasOwn(topicDescriptions, slug)) continue;
            const item = node('button', 'topic-button', label);
            item.type = 'button';
            item.setAttribute('aria-pressed', 'false');
            const hint = node('span', 'visually-hidden', topicDescriptions[slug]);
            hint.id = 'topic-hint-' + slug;
            item.setAttribute('aria-describedby', hint.id);
            const arrow = node('span', 'topic-arrow', '→');
            arrow.setAttribute('aria-hidden', 'true');
            item.append(arrow);
            item.addEventListener('pointerenter', event => {
                if (event.pointerType !== 'touch') showPreview(slug);
            });
            item.addEventListener('pointerleave', () => {
                showPreview(document.activeElement === item ? slug : null);
            });
            item.addEventListener('focus', () => showPreview(slug));
            item.addEventListener('blur', () => showPreview(null));
            item.addEventListener('click', () => {
                if (snapshotOrigin) {
                    location.href = '/rankings.html?category=' + encodeURIComponent(slug);
                    return;
                }
                selected = slug;
                topicList.querySelector('[aria-pressed="true"]')?.setAttribute('aria-pressed', 'false');
                item.setAttribute('aria-pressed', 'true');
                showPreview(slug);
                input.value = '이번 주 ' + label + ' 도구 순위는?';
                if (window.matchMedia('(hover: hover)').matches) input.focus();
            });
            topicList.append(item, hint);
        }
    };
    showTopics();
    if (snapshotOrigin) {
        document.querySelector('.topic-help').textContent = '카테고리를 선택하면 해당 주간 순위를 열어요.';
        $('public-ask-scope').hidden = false;
        publishedSearch();
    }
    form.hidden = false;

    function closeDetails() {
        if (!openDetails) return;
        openDetails.request.abort();
        openDetails.button.setAttribute('aria-expanded', 'false');
        openDetails.panel.hidden = true;
        openDetails.panel.replaceChildren();
        openDetails = null;
    }

    async function toggleDetails(fullName, button, panel) {
        const wasOpen = openDetails?.button === button;
        closeDetails();
        if (wasOpen) return;

        const request = new AbortController();
        openDetails = { request, button, panel };
        button.setAttribute('aria-expanded', 'true');
        panel.hidden = false;
        const status = node('p', 'hint', '저장소 정보를 불러오는 중입니다.');
        status.setAttribute('role', 'status');
        panel.append(status);
        try {
            let detail;
            if (snapshotOrigin) {
                const { details } = await getSnapshot();
                if (Object.hasOwn(details, fullName)) detail = details[fullName];
            } else {
                const url = endpoint + '/repository?' + new URLSearchParams({ name: fullName });
                const response = await fetch(url, {
                    headers: { Accept: 'application/json' },
                    signal: request.signal
                });
                if (response.status !== 404) {
                    if (!response.ok) throw new Error('Repository lookup failed');
                    detail = await response.json();
                }
            }
            if (request.signal.aborted) return;
            if (!detail) {
                status.textContent = 'ToolPick에서 이 저장소를 찾을 수 없습니다.';
                return;
            }
            if (detail.fullName !== fullName) throw new Error('Unexpected repository');
            status.textContent = labels[detail.categorySlug] || detail.categorySlug || '미분류';
            panel.append(node('p', 'description', detail.summaryKo || '저장된 한국어 요약이 없습니다.'));
            const weeklyChange = detail.weeklyChange == null
                ? '비교 기록 부족'
                : (detail.weeklyChange > 0 ? '+' : '') + fmt(detail.weeklyChange);
            panel.append(node('p', 'hint', '마지막 수집 스타 ' + fmt(detail.currentStars) +
                ' · 7일 스타 순변화 ' + weeklyChange));
            if (detail.latestDate) {
                const dates = detail.startDate
                    ? '비교 기간 ' + detail.startDate + ' ~ ' + detail.latestDate
                    : '마지막 수집일 ' + detail.latestDate;
                panel.append(node('p', 'hint', dates));
            }
        } catch {
            if (!request.signal.aborted) status.textContent = '저장소 정보를 가져오지 못했습니다. 다시 시도해 주세요.';
        }
    }

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (pending || button.disabled) return;

        const question = input.value.trim();
        closeDetails();
        answer.hidden = true;
        results.replaceChildren();
        if (!question) {
            message.textContent = errors[400];
            return;
        }
        pending = true;
        button.disabled = true;
        results.setAttribute('aria-busy', 'true');
        message.textContent = snapshotOrigin
            ? '질문을 확인하고 있습니다. 첫 요청은 시간이 걸릴 수 있습니다.'
            : '주간 순위를 조회하고 있습니다.';
        try {
            const response = await fetch(endpoint, {
                method: 'POST',
                headers: {
                    Accept: 'application/json',
                    'Content-Type': snapshotOrigin ? 'text/plain;charset=UTF-8' : 'application/json'
                },
                body: snapshotOrigin ? question : JSON.stringify({ question }),
                signal: snapshotOrigin ? AbortSignal.timeout(75_000) : undefined
            });
            if (!response.ok) {
                message.textContent = errors[response.status] || retryMessage;
                return;
            }
            const responseData = await response.json();
            const { category } = responseData;
            if (!Object.hasOwn(labels, category)) throw new Error('Invalid category');
            const items = snapshotOrigin ? (await getSnapshot()).rankings[category] : responseData.items;
            if (!Array.isArray(items)) throw new Error('Invalid ranking');
            const title = labels[category] + ' 주간 순위';
            if (!items.length) {
                message.textContent = title + '에 표시할 저장소가 없습니다. 7일 전 기록과 분석 결과가 있는 후보가 필요합니다.';
                return;
            }
            const first = items[0];
            $('answer-title').textContent = title;
            $('ask-period').textContent = first.start_date + ' ~ ' + first.end_date;
            message.textContent = items.length + '개 저장소를 찾았습니다.';
            for (const [index, item] of items.entries()) {
                const row = node('li', 'answer-row');
                const rank = node('span', 'answer-rank', String(index + 1).padStart(2, '0'));
                rank.setAttribute('aria-hidden', 'true');
                const repository = node('div', 'answer-repository');
                const name = node('a', 'name', item.full_name);
                name.href = detailURL(item.full_name, 'home');
                repository.append(name, node('span', 'hint', labels[item.category_slug] || item.category_slug));
                const actions = node('div', 'answer-actions');
                const url = safeGitHub(item.html_url);
                if (url) {
                    const link = node('a', 'row-action', 'GitHub ↗');
                    link.href = url;
                    link.target = '_blank';
                    link.rel = 'noopener noreferrer';
                    link.setAttribute('aria-label', item.full_name + ' GitHub 저장소');
                    actions.append(link);
                }
                const panel = node('section', 'ask-repository-detail');
                panel.id = 'ask-repository-' + index;
                panel.hidden = true;
                panel.setAttribute('aria-label', item.full_name + ' 저장소 설명');
                const details = node('button', 'ask-detail-toggle', '도구 설명');
                details.type = 'button';
                details.setAttribute('aria-label', item.full_name + ' 도구 설명');
                details.setAttribute('aria-controls', panel.id);
                details.setAttribute('aria-expanded', 'false');
                details.addEventListener('click', () => toggleDetails(item.full_name, details, panel));
                actions.append(details);
                row.append(rank, repository, node('span', 'ask-gain', '+' + fmt(item.star_change) + ' 스타'), actions, panel);
                results.append(row);
            }
            answer.hidden = false;
            if (answer.getBoundingClientRect().top > window.innerHeight - 120) {
                answer.scrollIntoView({ block: 'start' });
            }
        } catch {
            results.replaceChildren();
            message.textContent = retryMessage;
        } finally {
            pending = false;
            button.disabled = false;
            results.removeAttribute('aria-busy');
        }
    });

    if (snapshotOrigin) {
        button.disabled = false;
        return;
    }
    try {
        const { enabled } = await getJSON(endpoint);
        button.disabled = enabled !== true;
        if (button.disabled) message.textContent = errors[503];
    } catch {
        message.textContent = errors[503];
    }
}

async function discovery() {
    const list = $('list');
    const message = $('message');
    const search = $('discovery-search');
    const retry = $('discovery-retry');
    let rows = [];

    function render() {
        const query = search.value.trim().toLocaleLowerCase();
        const filtered = rows.filter(item =>
            [item.fullName, item.summaryKo].some(value =>
                String(value || '').toLocaleLowerCase().includes(query)
            )
        );
        list.replaceChildren();
        message.hidden = filtered.length > 0;
        message.textContent = rows.length
            ? '현재 목록에서 검색 결과가 없습니다.'
            : '표시할 신규 발견 저장소가 없습니다.';

        for (const item of filtered) {
            const li = node('li');
            const link = node('a', 'row discovery-row');
            link.href = detailURL(item.fullName, 'discovery');
            const body = node('div');
            body.append(
                node('div', 'name', item.fullName),
                node('p', 'description', item.summaryKo || '한국어 요약이 없습니다.'),
                node('div', 'meta', `ToolPick 첫 수집 ${item.firstSeen || '정보 없음'} · 7일 전 기록 없음`),
                node('span', 'row-action', '상세 보기 →')
            );
            const value = node('span', 'value', `★ ${fmt(item.stars)}`);
            value.append(node('small', '', '마지막 수집 스타'));
            link.append(body, value);
            li.append(link);
            list.append(li);
        }
    }

    async function load() {
        rows = [];
        list.replaceChildren();
        retry.hidden = true;
        search.disabled = true;
        message.hidden = false;
        message.textContent = '신규 발견 저장소를 불러오는 중입니다.';
        try {
            const data = await getJSON('/api/demo/discovery');
            if (!data || !Array.isArray(data.repositories)) throw new Error('Invalid response');
            rows = data.repositories;
            search.disabled = false;
            render();
        } catch {
            message.textContent = '신규 발견 목록을 불러오지 못했습니다. 다시 시도해 주세요.';
            retry.hidden = false;
        }
    }

    search.addEventListener('input', render);
    retry.addEventListener('click', load);
    await load();
}

async function detail() {
    const query = new URLSearchParams(location.search);
    const name = query.get('name');
    const from = query.get('from');
    const searchQuery = cleanSearchQuery(query.get('q'));
    const category = query.get('category');
    const back = $('back');
    const box = $('detail');

    if (from === 'discovery') {
        back.href = '/discovery.html';
        back.textContent = '← 신규 발견으로 돌아가기';
    } else if (from === 'search' && snapshotOrigin && searchQuery) {
        back.href = '/?' + new URLSearchParams({ q: searchQuery }) + '#search-answer';
        back.textContent = '← 검색 결과로 돌아가기';
    } else if (from === 'home' || from === 'search') {
        back.href = '/';
        back.textContent = '← 개발 도구 찾기로 돌아가기';
    } else {
        back.href = Object.hasOwn(labels, category)
            ? '/rankings.html?' + new URLSearchParams({ category })
            : '/rankings.html';
        back.textContent = '← 주간 순위로 돌아가기';
    }

    if (!name) {
        box.textContent = '저장소 이름이 없습니다. 목록에서 저장소를 선택해 주세요.';
        return;
    }

    try {
        let r;
        if (snapshotOrigin) {
            const { details } = await getSnapshot();
            if (!details || !Object.hasOwn(details, name)) {
                const liveLink = node('a', 'primary', '기존 웹에서 저장소 보기');
                liveLink.href = snapshotOrigin + detailURL(name, from || 'ranking', { category, searchQuery });
                box.replaceChildren(node('p', 'description', '이 저장소는 현재 게시본에 포함되어 있지 않습니다.'), liveLink);
                return;
            }
            r = details[name];
        } else {
            r = await getJSON('/api/demo/repository?name=' + encodeURIComponent(name));
        }
        box.replaceChildren();
        box.append(
            node('span', 'badge', labels[r.categorySlug] || r.categorySlug || '미분류'),
            node('h1', '', r.fullName)
        );

        const summary = node('section', 'detail-section');
        summary.append(
            node('h2', 'detail-heading', 'AI 한국어 요약'),
            node('p', 'detail-summary', r.summaryKo || 'AI 분석 결과가 아직 없습니다.')
        );
        box.append(summary);

        const metrics = node('div', 'metrics');
        const weekly = r.weeklyChange == null
            ? '비교 기록 부족'
            : (r.weeklyChange > 0 ? '+' : '') + fmt(r.weeklyChange);
        for (const [label, value] of [
            ['마지막 수집 스타', fmt(r.currentStars)],
            ['7일 스타 순변화', weekly]
        ]) {
            const metric = node('div', 'metric');
            metric.append(node('span', '', label), node('strong', '', value));
            metrics.append(metric);
        }
        box.append(metrics);

        const dates = node('div', 'detail-dates');
        dates.append(
            node('p', '', r.startDate && r.latestDate
                ? `스냅샷 비교: ${r.startDate} ~ ${r.latestDate}`
                : `비교 기록 부족 · 마지막 수집일: ${r.latestDate || '정보 없음'}`),
            node('p', '', `ToolPick 첫 수집일: ${r.firstSeen || '정보 없음'} · GitHub 생성일과 다릅니다.`),
            node('p', '', '표시된 스타 수는 실시간이 아닌 수집 시점의 값입니다.')
        );
        box.append(dates);

        const url = safeGitHub(r.htmlUrl);
        if (url) {
            const link = node('a', 'primary detail-github', 'GitHub 저장소 방문 ↗');
            link.href = url;
            link.target = '_blank';
            link.rel = 'noopener noreferrer';
            box.append(link);
            box.append(node('p', 'detail-link-note', '새 탭에서 GitHub 저장소가 열립니다.'));
        } else {
            box.append(node('p', 'detail-link-note', '유효한 GitHub 주소를 확인할 수 없습니다.'));
        }
    } catch {
        box.textContent = snapshotOrigin
            ? '게시된 저장소 정보를 불러오지 못했습니다. 새로고침해 다시 시도해 주세요.'
            : '저장소 정보를 불러오지 못했습니다. 서버 상태와 저장소 이름을 확인해 주세요.';
    }
}

function mcpGuide() {
    const endpoint = $('mcp-endpoint');
    const copy = $('mcp-copy');
    const message = $('mcp-copy-status');
    if (snapshotOrigin) {
        document.querySelectorAll('[data-mcp-endpoint]').forEach(element => {
            element.textContent = snapshotOrigin + '/public-mcp';
        });
    }
    if (!navigator.clipboard?.writeText) return;

    copy.hidden = false;
    copy.addEventListener('click', async () => {
        try {
            await navigator.clipboard.writeText(endpoint.textContent);
            message.textContent = 'MCP 주소를 복사했습니다.';
        } catch {
            message.textContent = '주소를 선택해 직접 복사해 주세요.';
        }
    });
}

const page=document.body.dataset.page;
if(page==='home') {
    rankingQuestions();
} else if(page==='ranking') {
    status();
    ranking();
} else if(page==='discovery') {
    status();
    discovery();
} else if(page==='detail') {
    detail();
} else if(page==='mcp-guide') {
    mcpGuide();
}
