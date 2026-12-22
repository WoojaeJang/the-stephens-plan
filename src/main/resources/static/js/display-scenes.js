import { esc, practiceAverage, scenes, teams, chance } from './poll.js';
import { cumulativeTable } from './result-scores.js';
import { quizGrid, quizHeading } from './quiz-options.js';

const games = { PLATFORM: '01', QUIZ: '02', SILENT_ORDER: '03' };
const metric = (method) => method === 'MEAN' ? '평균' : '중앙값';
const seq = (n) => String(n).padStart(2, '0');
const slide = (type, tag, title, body, formatTitle = esc) => `<section class="board slide ${type}">
  <header class="board-head"><p>${esc(tag)}</p><h1>${formatTitle(title)}</h1></header>${body}</section>`;

function decision(scene, d) {
  const winner = d.options.find(o => o.id === d.result.winner);
  const scoring = scene === 'VOTE_3' && d.method;
  const selected = scoring ? ' · 네 조 모두 ' + metric(d.method) + ' 적용' : '';
  const meanings = {
    VOTE_1: { A: '모든 테이블이 함께', B: '천국조와 연옥조' },
    VOTE_2: { A: '임시조장 → 조장', B: '임시조장 → 부조장' },
  };
  const options = d.options.map(o => {
    let example = '';
    const won = winner.id === o.id;
    let heading = meanings[scene]?.[o.id], text = d.rules?.[o.id];
    if (scene === 'VOTE_2') text = '각 교류조에서 ' + (o.id === 'A' ? '부조장' : '조장') + ' 한 명을 새로 뽑습니다.';
    if (scene === 'VOTE_3') {
      const method = d.methods?.find(m => m.id === o.id)?.method;
      if (method) {
        heading = '조별 ' + metric(method);
        text = method === 'MEAN'
          ? '조원들의 개인 총점을 모두 더한 뒤 출전한 조원 수로 나눕니다.'
          : '개인 총점을 순서대로 놓고 가운데 점수를 고릅니다. 인원이 짝수면 가운데 두 점수의 평균을 씁니다.';
        example = method === 'MEAN' ? '1,200 ÷ 4 = 300점' : '(200 + 300) ÷ 2 = 250점';
      }
    }
    return `<article class="decision ${won ? 'selected' : ''}">
      <div><h2>${esc(o.label)}</h2><strong>${d.result.counts[o.id]}표</strong></div>
      <h3>${esc(heading)}</h3><p>${esc(text)}</p>
      ${example ? `<p class="score-example">${example}</p>` : ''}</article>`;
  }).join('');
  const tag = 'CHOICE 0' + scene.at(-1) + '　/　' + (scoring
    ? `다음 게임 ‘${scenes.QUIZ}’ 조별 점수 산정 방식` : '투표 결과');
  const sample = scoring
    ? '<p class="score-sample">예시　퀴즈 20문항을 마친 네 사람의 개인 총점이 <b>100점 · 200점 · 300점 · 600점</b>이라면?</p>'
    : '';
  return slide('decisions', tag, winner.label + ' 선택' + selected,
    `${sample}<div class="duo">${options}</div>`);
}

function election(d) {
  const role = d.role === '부조장' ? '조장' : '부조장';
  const groups = teams.map(team => {
    const members = d.leaders.filter(p => p.teamNo === team);
    const names = members.map(p => `<li class="${p.leader ? 'assigned' : ''}">
      ${esc(p.name)}${p.leader ? '<small>임시조장 → ' + role + '</small>' : ''}</li>`).join('');
    return `<article><h2>${team}조 <small>교류조</small></h2><ul>${names || '<li>참석자 없음</li>'}</ul></article>`;
  }).join('');
  return slide('election', 'CHOICE 02　/　' + d.choice,
    '각 교류조에서 ' + d.role + '을 뽑아 주세요', `<div class="four-columns">${groups}</div>`);
}

function officers(d) {
  const groups = d.officers.map(p => `<article><h2>${p.teamNo}조 <small>교류조</small></h2>
    <div><small>조장</small><strong>${esc(p.leader)}</strong></div>
    <div><small>부조장</small><strong>${esc(p.deputy)}</strong></div></article>`).join('');
  return slide('election officers', 'CHOICE 02　/　' + d.choice,
    '교류조 조장 · 부조장', `<div class="four-columns">${groups}</div>`);
}

function teamChoice(d) {
  const selected = teams.map(t => `<span>${t}조　<b>${chance[d.chances?.[t]] ?? '선택 중'}</b></span>`).join('');
  return slide('decisions', 'CHOICE 04　/　침묵의 정렬', '우리 조의 찬스를 선택하세요',
    `<div class="duo">
      <article class="decision"><div><h2>권한</h2><strong>${d.authoritySeconds}초</strong></div>
        <h3>대표 혼자 결정합니다</h3><p>대표가 말없이 최대 두 쌍의 자리를 바꿉니다.</p></article>
      <article class="decision"><div><h2>소통</h2><strong>${d.communicationSeconds}초</strong></div>
        <h3>대표와 조원 한 명이 상의합니다</h3><p>대표가 고른 조원 한 명과만 의논하고 한 쌍의 자리를 바꿉니다.</p></article>
    </div><div class="selections">${selected}</div>
    <p class="instruction">각 조는 대표 한 명과 찬스 한 가지를 정하세요. 사용 여부는 대표가 결정합니다. 조별 총 ${d.limit}회, 라운드당 한 번까지!</p>`);
}

function attendance({ teams, first, entered, total }) {
  const title = first.length
    ? first.map(t => t + '조').join(' · ') + (first.length > 1 ? ' 동시 입장 완료!' : '가 가장 먼저 입장을 마쳤습니다!')
    : '우리 조는 모두 입장했나요?';
  const groups = teams.map(t => {
    const full = t.members.length > 0 && t.entered === t.members.length;
    const label = first.includes(t.teamNo) ? '1위' : full ? '완료' : '';
    const list = t.members.map(m => `<li class="${m.entered ? 'entered' : ''}">
      <span>${esc(m.name)}</span><b>${m.entered ? '✓ 입장' : '대기'}</b></li>`).join('');
    return `<article class="${first.includes(t.teamNo) ? 'first-in' : ''}">
      <h2>${t.teamNo}조 <em>${label}</em><span>${t.entered} / ${t.members.length}명</span></h2>
      <ul>${list || '<li>출석 대상 없음</li>'}</ul></article>`;
  }).join('');
  return slide('entry-list', `CHECK-IN　·　입장 ${entered} / ${total}명`, title,
    `<div class="four-columns">${groups}</div>`);
}

function practiceSummary(d) {
  if (!d.practice) return '';
  const groups = d.practice.map((t, i) => `<article>
    <h3>${t.count ? i + 1 + '위　' : ''}${t.teamNo}조 <b>${t.bonus ? '+' + t.bonus + '점' : '—'}</b></h3>
    <p>${t.count ? t.points + '점 ÷ ' + t.count + '명' : '집계 대상 없음'} <strong>${practiceAverage(t)}</strong></p>
  </article>`).join('');
  return `<h2>조별 평균　<span>순위 보너스</span></h2><div class="four-columns practice-groups">${groups}</div>`;
}

function quizAnswer(d, practice) {
  const list = quizGrid(d.options, { result: d.result });
  const top = Array.from({ length: 10 }, (_, i) => {
    const p = d.top?.[i];
    const rank = '<strong>' + (i + 1) + '위</strong>';
    if (!p) return '<li class="empty-place">' + rank + '<span>—</span></li>';
    return `<li>${rank}<span>${esc(p.name)}</span><small>${p.teamNo ? p.teamNo + '조' : ''}</small>
      <b>+${p.points}점</b></li>`;
  }).join('');
  const label = practice ? '연습 OX' : (d.corrected ? '정답 정정' : 'QUIZ') + '　/　' + seq(d.number);
  const prize = practice && d.top?.length
    ? `<b class="practice-prize">개인 경품　1위　${esc(d.top[0].name)}</b>` : '';
  return slide(practice ? 'answer-board practice-answer' : 'answer-board', label + '　·　정답 공개', d.text,
    `${list}<h2>이번 문항 정답자　<span>TOP 10</span>${prize}</h2><ol class="quiz-top">${top}</ol>` +
      (practice ? practiceSummary(d) : ''), quizHeading);
}

function individual({players, questionCount}) {
  const groups = Math.min(4, Math.max(1, Math.ceil(players.length / 12)));
  const size = Math.ceil(players.length / groups);
  const columns = Array.from({length:groups}, (_,col) => {
    const offset = col * size;
    const rows = players.slice(offset, offset + size).map((p, i) => {
      const rank = offset + i + 1;
      return `<div class="person-score ${rank <= 10 ? 'top-ten' : ''}"><b>${rank}</b>
        <span>${esc(p.name)}</span><small>${p.teamNo}조</small><strong>${p.total}</strong></div>`;
    }).join('');
    return `<article><div class="person-score cols"><span>순위</span><span>이름</span>
      <span>조</span><span>총점</span></div>${rows}</article>`;
  }).join('');
  return slide('individual', 'GAME 02　/　' + scenes.QUIZ + '　·　' + players.length + '명' +
    (questionCount ? '　·　' + questionCount + '문항 집계' : ''),
    '개인 종합 순위', `<div class="four-columns">${columns}</div>`);
}

export const tieNote = d => d.decisions?.length
  ? `<p class="tie-note"><b>동점 판정</b>　${d.decisions.map(esc).join('　/　')}</p>` : '';

function quizBreakdown(d, row) {
  const mean = d.method === 'MEAN';
  const players = d.players.filter(p => p.teamNo === row.teamNo).sort((a,b) => b.total - a.total);
  const count = players.length, lo = Math.floor((count - 1) / 2), hi = Math.floor(count / 2);
  const sum = players.reduce((total, p) => total + p.total, 0);
  const math = !count ? '출전자 없음' : mean ? sum + ' ÷ ' + count
    : lo === hi ? '가운데 ' + players[hi].total + '점'
      : '(' + players[lo].total + ' + ' + players[hi].total + ') ÷ 2';
  const members = players.map((p,i) => `<li class="${!mean && (i===lo || i===hi) ? 'middle' : ''}">
    <span>${esc(p.name)}</span><b>${p.total}점</b></li>`).join('');
  return `<div class="calculation">${math}</div><ul>${members}</ul>`;
}

function gameResult(s) {
  const {rows, players, method, questionCount} = s.data;
  const game = Number(s.scene.at(-1));
  const title = [null, scenes.PLATFORM, scenes.QUIZ, scenes.SILENT_ORDER][game];
  const competition = s.board?.order?.length === 4 && s.board.source === '게임 ' + game;
  const raw = players ? '조별 ' + metric(method) : '원점수';
  const cards = rows.map(row => `<article>
    <h2><span>${row.rank}위</span>${row.teamNo}조</h2>
    <strong class="earned">+${row.points}<small>점</small></strong>
    <p class="raw">${raw}　<b>${row.score.toLocaleString('ko-KR')}점</b></p>
    ${players ? quizBreakdown(s.data, row) : ''}
  </article>`).join('');
  const teamsAt = start => rows.slice(start, start + 2).map(row => row.teamNo + '조').join('　');
  const bands = competition ? `<div class="result-groups">
    <strong>천국조　·　${teamsAt(0)}</strong><strong>연옥조　·　${teamsAt(2)}</strong></div>` : '';
  const tag = 'GAME ' + seq(game) + '　/　조별 결과' + (questionCount ? '　·　' + questionCount + '문항 집계' : '');
  const hint = game === 3 ? '최종 순위는 시상식에서 공개합니다.' : '다음　/　누적 점수표';
  const type = 'game-result' + (competition ? '' : ' undivided') + (players ? ' quiz-teams' : '');
  return slide(type, tag, title,
    `<div class="result-cards">${cards}</div>${bands}${tieNote(s.data)}<p class="result-hint">${hint}</p>`);
}

function cumulative(s) {
  const game = Number(s.scene.at(-1));
  return slide('running-totals', 'GAME ' + seq(game) + '　/　현재까지', '누적 점수표',
    cumulativeTable(s.board.games, s.board.extraPoints) +
    `<p class="result-hint">게임별 순위 점수와 추가 점수를 합산했습니다.　·　다음　/　경품 추첨 ${2 * game - 1} · ${2 * game}</p>`);
}

export function presentation(s) {
  const { scene, phase, data: d } = s;
  if (scene === 'ATTENDANCE' && d.attendance) return attendance(d.attendance);
  if (scene === 'CHOICE_4') return teamChoice(d);
  if (phase === 'ELECTION') return election(d);
  if (phase === 'APPOINTED') return officers(d);
  if (scene.startsWith('VOTE_') && d.result?.winner) return decision(scene, d);
  if (games[scene] && phase === 'SETUP' && !d.number)
    return `<div class="game-title"><span>GAME ${games[scene]}</span><h1>${scenes[scene]}</h1></div>`;
  if (phase === 'RULES') return instructions(scene,d);
  if (d.result && (d.top || scene === 'PRACTICE' || scene === 'QUIZ'))
    return quizAnswer(d, scene === 'PRACTICE');
  if (scene === 'RESULT_2' && phase === 'INDIVIDUAL') return individual(d);
  if (scene.startsWith('RESULT_') && phase === 'PUBLISHED' && d.rows) return gameResult(s);
  if (phase === 'CUMULATIVE') return cumulative(s);
  return '';
}

// Small line diagrams use the same projection palette and stay sharp at any resolution.
const figure = (x,y) => `<g transform="translate(${x} ${y})"><circle cy="-22" r="6"/>
  <path d="M-11 0v-4a11 11 0 0 1 22 0v4z"/></g>`;
const row = (y) => [49,90,131].map(x=>figure(x,y)).join('');
const timer = (seconds) => `<circle cx="90" cy="53" r="31"/><path d="M82 12h16m-8 1v9m26 0 5 5-5 5"/>
  <text x="90" y="61">${seconds}s</text>`;
const drawings = {
  platform: `<path class="tint" d="m16 65 74-18 74 18-74 23z"/><path d="M90 48v39" stroke-dasharray="4 5"/>${row(64)}`,
  hold: timer(5) + '<path d="M43 35h-9m11 16H23m20 16H32"/>',
  retry: timer(20) + '<path d="M47 65a46 46 0 0 1 9-42m-15 3 16-5-1 16"/>',
  phone: `<rect class="tint" x="59" y="5" width="62" height="90" rx="9"/>
    <path d="M83 14h14m-13 73h12M41 32l-8-7m7 22H26m113-15 8-7m-7 22h14"/>
    <text x="90" y="44">?</text><circle cx="77" cy="62" r="8"/><path d="m96 55 14 14m0-14-14 14"/>`,
  press: `<rect class="tint" x="29" y="10" width="122" height="30" rx="6"/>
    <path d="m41 24 5 5 9-10m11 6h61"/><rect class="submit-key" x="29" y="49" width="122" height="36" rx="6"/>
    <text class="submit-label" x="90" y="74">제출하기</text>
    <path fill="#141d28" d="m133 69 22 14-11 2-6 12z"/>`,
  score: `<path class="tint" d="M21 87V47h46v40zm46 0V29h46v58zm46 0V57h46v30z"/>
    <path d="m77 11 9 9 17-16"/><text x="44" y="75">2</text><text x="90" y="65">1</text><text x="136" y="80">3</text>`,
  watch: `<rect x="47" y="7" width="86" height="35" rx="4"/>
    <path d="M74 24q16-18 32 0-16 18-32 0z"/><circle cx="90" cy="24" r="4"/>
    ${figure(40,84)}<path d="M40 48V22m-6 6 6-6 6 6"/>
    <g class="tint">${figure(95,77)}${figure(132,77)}
    <path d="m90 87 5 5 5-5m27 0 5 5 5-5"/></g>`,
  order: `${figure(49,44)}${figure(131,44)}<g class="tint">${figure(90,94)}</g>
    <path d="M90 57V18m-8 8 8-8 8 8M27 53h33m60 0h33"/>`,
  swap: `${figure(51,64)}${figure(129,64)}<path d="M48 23q42-20 84 0m-14 4 14-4-7-11M132 77q-42 20-84 0m14-4-14 4 7 11"/>`,
};

function quizRules(d) {
  const speed = d.firstPoints > 0 && d.step > 0;
  const points = speed
    ? `정답 접수 순서에 따라 ${d.firstPoints}점부터 ${d.step}점씩 낮아집니다.`
    : `정답을 맞히면 ${d.firstPoints}점을 받습니다.`;
  return [
    ['phone', '앞 화면 보기', '문제는 앞 화면에만 나옵니다. 휴대폰에서 같은 위치의 보기를 고르세요.'],
    ['press', '제출은 한 번만', '답은 제출 전까지 바꿀 수 있습니다. 마감 전에 ‘제출하기’를 누르세요.'],
    ['score', speed ? '빠를수록 고득점' : '정답 점수', points + ' 오답과 미응답은 0점입니다.'],
  ];
}

function quizMethod(d) {
  const rule = d.method
    ? `조원별 총점의 <strong>${metric(d.method)}</strong>을 구합니다.`
    : '선택 3에서 정한 방식으로 조 점수를 계산합니다.';
  return `<p class="quiz-method"><b>조별 점수</b>각자 ${esc(d.rounds)}문항의 점수를 더한 뒤 ${rule}</p>`;
}

function instructions(scene,d) {
  const rules = {
    PLATFORM: [
      ['platform','종이 위로 모이기','한 라운드는 1분입니다. 한 장의 종이 위에 함께 올라가세요. 매 라운드 종이를 반으로 접습니다.'],
      ['hold','5초 동안 버티기','종이 밖 바닥에 닿지 않고 5초를 버티면 성공! 성공한 인원만큼 점수를 얻습니다.'],
      ['retry','한 명 빼고 재도전','바닥에 닿으면 한 명이 빠집니다. 20초 동안 다시 자리를 잡고 5초에 도전하세요.'],
    ],
    QUIZ: quizRules(d),
    SILENT_ORDER: [
      ['watch','대표만 앞을 보세요','대표는 화면과 줄을 지켜봅니다. 다른 조원은 등을 돌리고 기다리세요. 말이나 몸짓으로 힌트를 주면 감점!'],
      ['order','한 명씩 줄 서기','차례가 되면 화면을 보고 말없이 자리를 정하세요. 이미 선 사람은 자리만 내주세요. 대표가 마지막에 입장합니다.'],
      ['swap','대표가 찬스 결정','대표가 찬스를 쓸지 정합니다. 조별 총 ' + d.chanceLimit + '회, 라운드당 한 번까지. 제자리에 서면 득점하고 같은 값끼리는 순서가 자유롭습니다.'],
    ],
  };
  const steps = rules[scene].map(([picture, title, text], i) => `<article>
    <svg viewBox="0 0 180 100" aria-hidden="true">${drawings[picture]}</svg>
    <h2><span>${seq(i+1)}</span>${title}</h2><p>${esc(text)}</p></article>`).join('');
  const quiz = scene === 'QUIZ';
  const tag = 'GAME ' + games[scene] + (quiz ? '　/　OX · 4지선다 퀴즈' : '　/　게임 방법');
  const prizes = d.rankPoints
    ? `<div class="rank-strip"><b>순위 점수</b>${d.rankPoints.map((n,i) =>
        `<span>${i + 1}위 <strong>${n}점</strong></span>`).join('')}</div>` : '';
  return slide('rules', tag, scenes[scene] + '　·　' +
    (quiz ? '총 ' : '기본 ') + d.rounds + (quiz ? '문항' : '라운드'),
    `<div class="steps">${steps}</div>` + prizes + (quiz ? quizMethod(d) : ''));
}
