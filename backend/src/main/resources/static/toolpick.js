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
            body.append(node('div','name',item.full_name),node('p','description',item.summary_ko||'한국어 요약이 없습니다.'),node('div','meta',labels[item.category_slug]||item.category_slug||'미분류'));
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
async function discovery() {
    try {
        const data=await getJSON('/api/demo/discovery');
        const list=$('list');
        list.replaceChildren();
        $('message').textContent=data.repositories.length?'':'표시할 신규 발견 저장소가 없습니다.';
        $('message').hidden=data.repositories.length>0;
        for(const item of data.repositories) {
            const li=node('li');
            const a=node('a','row discovery-row');
            a.href=detailURL(item.fullName,'discovery');
            const body=node('div');
            body.append(node('div','name',item.fullName),node('p','description',item.summaryKo||'AI 분석을 기다리고 있습니다.'),node('div','meta',`ToolPick 첫 수집 ${item.firstSeen||'정보 없음'} · 주간 비교 기록 확인 중`));
            const value=node('span','value',`★ ${fmt(item.stars)}`);
            value.append(node('small','','현재 스타'));
            a.append(body,value);
            li.append(a);
            list.append(li);
        }
    } catch {
        $('message').textContent='신규 발견 목록을 불러오지 못했습니다.';
    }
}
async function detail() {
    const q=new URLSearchParams(location.search),name=q.get('name'),from=q.get('from');
    $('back').href=from==='discovery'?'/discovery.html':'/';
    if(!name) {
        $('detail').textContent='저장소 이름이 없습니다.';
        return;
    }
    try {
        const r=await getJSON('/api/demo/repository?name='+encodeURIComponent(name));
        const box=$('detail');
        box.replaceChildren();
        box.append(node('span','badge',labels[r.categorySlug]||r.categorySlug||'미분류'),node('h1','',r.fullName),node('p','detail-summary',r.summaryKo||'AI 분석 결과가 아직 없습니다.'));
        const metrics=node('div','metrics');
        for(const [label,value] of [['현재 스타',fmt(r.currentStars)],['7일 스타 순변화',r.weeklyChange===null?'비교 기록 부족':(r.weeklyChange>0?'+':'')+fmt(r.weeklyChange)]]) {
            const m=node('div','metric');
            m.append(node('span','',label),node('strong','',value));
            metrics.append(m);
        }
        box.append(metrics,node('p','hint',r.startDate?`스냅샷 비교: ${r.startDate} ~ ${r.latestDate}`:`7일 전 또는 최신 스냅샷이 없습니다. 마지막 수집일: ${r.latestDate||'정보 없음'}`),node('p','hint',`ToolPick 첫 수집일: ${r.firstSeen||'정보 없음'} · GitHub 생성일과 다릅니다.`));
        const url=safeGitHub(r.htmlUrl);
        if(url) {
            const a=node('a','primary','GitHub 저장소 방문 ↗');
            a.href=url;
            a.target='_blank';
            a.rel='noopener noreferrer';
            box.append(a);
        }
    } catch {
        $('detail').textContent='저장소 정보를 불러오지 못했습니다. 서버 상태와 저장소 이름을 확인해 주세요.';
    }
}
const page=document.body.dataset.page;
if(page==='ranking') {
    status();
    ranking();
} else if(page==='discovery') {
    status();
    discovery();
} else if(page==='detail') {
    detail();
}
