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
    const r=await fetch(url, {
        headers: {
            Accept:'application/json'
        }
    });
    if(!r.ok)throw new Error('HTTP '+r.status);
    return r.json();
}
function detailURL(name,from) {
    return '/repository.html?name='+encodeURIComponent(name)+'&from='+encodeURIComponent(from);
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
            $('stale').textContent='오늘 수집 기록이 아직 없습니다';
        }
    } catch {
        $('period').textContent='수집일을 확인하지 못했습니다.';
    }
}
async function ranking() {
    let rows=[], category='all', requestId=0;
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
            a.href=detailURL(item.full_name,'ranking');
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
            if(id===requestId)msg.textContent='순위를 불러오지 못했습니다. 서버와 DB 연결을 확인해 주세요.';
        }
    }
    $('search').addEventListener('input',render);
    drawFilters();
    load();
}
async function rankingQuestions() {
    const endpoint = '/api/demo/ranking-questions';
    const form = $('ask-form');
    const input = $('ask-question');
    const button = $('ask-submit');
    const message = $('ask-status');
    const results = $('ask-results');
    const errors = {
        400: '질문을 1자 이상 200자 이하로 입력해 주세요.',
        422: 'ToolPick의 주간 순위에 대해 질문해 주세요. 예를 들어 “이번 주 보안 도구 순위는?”이라고 물어볼 수 있습니다.',
        503: 'AI 질문을 사용하려면 서버에 Gemini API 키를 설정해 주세요.'
    };
    const retryMessage = '순위를 가져오지 못했습니다. 잠시 뒤 다시 질문해 주세요.';
    let pending = false;
    let openDetails = null;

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
            const url = endpoint + '/repository?' + new URLSearchParams({ name: fullName });
            const response = await fetch(url, {
                headers: { Accept: 'application/json' },
                signal: request.signal
            });
            if (request.signal.aborted) return;
            if (response.status === 404) {
                status.textContent = 'ToolPick에서 이 저장소를 찾을 수 없습니다.';
                return;
            }
            if (!response.ok) throw new Error('Repository lookup failed');
            const detail = await response.json();
            if (request.signal.aborted) return;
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
        if (pending || input.disabled) return;

        const question = input.value.trim();
        closeDetails();
        results.replaceChildren();
        if (!question) {
            message.textContent = errors[400];
            return;
        }
        pending = true;
        button.disabled = true;
        results.setAttribute('aria-busy', 'true');
        message.textContent = '질문의 카테고리를 찾고 주간 순위를 조회하는 중입니다.';
        try {
            const response = await fetch(endpoint, {
                method: 'POST',
                headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
                body: JSON.stringify({ question })
            });
            if (!response.ok) {
                message.textContent = errors[response.status] || retryMessage;
                return;
            }
            const { category, items } = await response.json();
            if (!Array.isArray(items) || !Object.hasOwn(labels, category)) throw new Error('Invalid ranking');
            const title = labels[category] + ' 주간 순위';
            if (!items.length) {
                message.textContent = title + '에 표시할 저장소가 없습니다. 7일 전 기록과 분석 결과가 있는 후보가 필요합니다.';
                return;
            }
            const first = items[0];
            message.textContent = title + ' · ' + first.start_date + ' ~ ' + first.end_date;
            for (const [index, item] of items.entries()) {
                const row = node('li');
                const name = node('a', 'name', item.full_name);
                name.href = detailURL(item.full_name, 'ranking');
                row.append(name, node('span', 'ask-gain', '+' + fmt(item.star_change) + ' 스타'));
                const url = safeGitHub(item.html_url);
                if (url) {
                    const link = node('a', 'row-action', 'GitHub ↗');
                    link.href = url;
                    link.target = '_blank';
                    link.rel = 'noopener noreferrer';
                    link.setAttribute('aria-label', item.full_name + ' GitHub 저장소');
                    row.append(link);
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
                row.append(details, panel);
                results.append(row);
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

    try {
        const { enabled } = await getJSON(endpoint);
        if (typeof enabled !== 'boolean') return;
        $('ranking-ask').hidden = false;
        input.disabled = !enabled;
        button.disabled = !enabled;
        if (!enabled) message.textContent = errors[503];
    } catch {
        // The question endpoint is available when the local MCP profile is active.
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
    const fromDiscovery = query.get('from') === 'discovery';
    const back = $('back');
    const box = $('detail');

    back.href = fromDiscovery ? '/discovery.html' : '/';
    back.textContent = fromDiscovery ? '← 신규 발견으로 돌아가기' : '← 주간 순위로 돌아가기';

    if (!name) {
        box.textContent = '저장소 이름이 없습니다. 목록에서 저장소를 선택해 주세요.';
        return;
    }

    try {
        const r = await getJSON('/api/demo/repository?name=' + encodeURIComponent(name));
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
        box.textContent = '저장소 정보를 불러오지 못했습니다. 서버 상태와 저장소 이름을 확인해 주세요.';
    }
}

const page=document.body.dataset.page;
if(page==='ranking') {
    status();
    ranking();
    rankingQuestions();
} else if(page==='discovery') {
    status();
    discovery();
} else if(page==='detail') {
    detail();
}
