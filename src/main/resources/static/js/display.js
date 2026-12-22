import { testInfo } from './test-games.js';
import { $, esc, api, clockText, poll, notice, scenes, phases, teams, topicTitle, valueLabel, chance } from './poll.js';
import { quizCaption, quizGrid, quizHeading } from './quiz-options.js';
import { clearDraw, renderDraw } from './display-draw.js';
import { presentation, tieNote } from './display-scenes.js';
const screen = $('#screen'),
  qr = $('#qr-box');
let last = '',
  shownScene = '',
  qrUrl = null,
  qrRetryAt = 0,
  localQr = false,
  serverQr = false;
const currentRound = (d) =>
  'ROUND ' + String(d.number ?? 1).padStart(2, '0') + ' / ' + String(d.rounds ?? 5).padStart(2, '0');
function centered(title, subtitle = '', extra = '') {
  return (
    '<div class="screen-center"><h1>' +
    esc(title) +
    '</h1>' +
    (subtitle ? '<p>' + esc(subtitle) + '</p>' : '') +
    extra +
    '</div>'
  );
}
function board(title, caption, body) {
  return (
    '<section class="board"><div class="board-head"><p>' +
    esc(caption) +
    '</p><h1>' +
    esc(title) +
    '</h1></div>' +
    body +
    '</section>'
  );
}
function cards(rows, render) {
  return (
    '<div class="quad">' +
    rows.map((x) => '<article class="stage-team">' + render(x) + '</article>').join('') +
    '</div>'
  );
}
function voteTitle(scene) {
  const scoring = scene === 'VOTE_3';
  return `<span class="eyebrow">CHOICE 0${scene.at(-1)}${scoring ? '　/　다음 게임 ‘' + scenes.QUIZ + '’' : ''}</span>
    <h1>${scoring ? '조별 점수 산정 방식' : '선택'}</h1>`;
}

function prompt(s, d) {
  const res = d.result;
  if (!s.scene.startsWith('VOTE_')) {
    const caption = d.corrected ? '퀴즈 정답 정정' : quizCaption(s.scene, d.number);
    return `<div class="board screen-center quiz-screen"><span class="eyebrow">${esc(caption)}</span>
      <h1 class="show-heading">${quizHeading(d.text)}</h1>${quizGrid(d.options, { result: res })}</div>`;
  }
  const opts =
    '<div class="display-options">' +
    d.options
      .map((o) => {
        const win = res && (o.id === res.winner || o.id === res.correctId);
        return (
          '<div class="display-option ' +
          (win ? 'win' : '') +
          '">' +
          esc(o.label) +
          (res ? '<small>' + (win ? '◆　' : '') + esc(res.counts[o.id]) + '표</small>' : '') +
          '</div>'
        );
      })
      .join('') +
    '</div>';
  const caption =
    s.phase === 'TIED'
      ? '동수입니다. 다시 투표합니다.'
      : s.phase === 'REVEALED'
        ? '선택 결과'
        : s.phase === 'CLOSED'
          ? '투표 마감 · 결과 공개 대기'
          : '참가자 투표 진행 중';
  return `<div class="screen-center vote-screen">${voteTitle(s.scene)}${opts}<p>${caption}</p></div>`;
}
function platform(s, d) {
  if (!d.teams)
    return centered(
      '최후의 발판',
      s.phase === 'SETUP' ? '조별 출전자를 정합니다.' : '도전 인원을 확인하고 있어요.',
    );
  const success = s.phase === 'RESULTS_SHOWN';
  const title = { ROUND_RUNNING: '도전 진행 중', ROUND_ENDED: '도전 종료 · 성공 인원 확인 중',
    RESULTS_SHOWN: '성공 인원 공개' }[s.phase] ?? '도전 인원 확정';
  return board(
    title,
    currentRound(d) + '　·　최후의 발판',
    cards(
      d.teams,
      (t) =>
        '<h2>' +
        t.teamNo +
        '조</h2><div class="count">' +
        (success ? t.successCount : t.attemptCount) +
        '<small>명</small></div><div class="person-icons">' +
        Array.from(
          { length: t.attemptCount },
          (_, i) => '<i class="person-icon ' + (success && i >= t.successCount ? 'miss' : '') + '"></i>',
        ).join('') +
        '</div><small>' +
        (success ? '도전 ' + t.attemptCount + '명' : '5초 버티기') +
        '</small>',
    ),
  );
}
function silent(s, d) {
  const count = d.teamSize ? '조별 ' + d.teamSize + '명 출전' : '';
  if (!d.topic) return centered('대표만 앞을 보세요', '나머지 조원은 자기 차례까지 뒤돌아 서세요.',
    '<span class="eyebrow">' + currentRound(d) + (count ? '　·　' + count : '') + '</span>');
  const title = topicTitle(d.topic, d.direction);
  if (s.phase === 'ALIGNING' && d.turn) {
    const lastTurn = d.turn === d.teamSize;
    const slots = Array.from({ length: d.teamSize }, (_, i) =>
      `<i class="${i + 1 === d.turn ? 'now' : i < d.turn ? 'past' : ''}"></i>`).join('');
    return `<section class="entry-stage">
      <div class="eyebrow">${currentRound(d)}　·　정렬 주제</div>
      <h1>${esc(title)}</h1>
      <div class="entry-cue"><span>${lastTurn ? '각 조 대표 입장' : d.turn + '번째 참가자 입장'}</span>
        <b>${d.turn} / ${d.teamSize}</b></div>
      <div class="entry-track" aria-hidden="true">${slots}</div>
      <p>${lastTurn ? '대표도 줄에 서세요. 모두 정렬한 뒤 대표가 찬스 사용을 결정합니다.' :
        '해당 차례만 돌아서세요. 대표는 말이나 몸짓으로 힌트를 줄 수 없습니다.'}</p>
    </section>`;
  }
  if (!d.entries) {
    const extra =
      s.phase === 'CHANCE'
        ? cards(
            teams,
            (t) =>
              '<h2>' +
              t +
              '조</h2><p>' +
              esc(chance[d.chances?.[t]] ?? '') +
              ' · ' +
              (d.used?.includes(t) ? '사용' : '대기') +
              '</p>',
          )
        : '';
    const help =
      s.phase === 'CHANCE'
        ? '대표가 사용 결정　·　권한은 대표 혼자 ' + d.authoritySeconds + '초　·　소통은 대표와 조원 1명 ' + d.communicationSeconds + '초'
        : '말없이 조별로 줄을 맞춰 주세요.';
    return centered(title, count ? count + '　·　' + help : help, extra);
  }
  const summary = (d.scores ?? []).reduce((a, t) => [a[0] + t.marked, a[1] + t.total], [0, 0]);
  return board(
    title,
    currentRound(d) +
      '　·　' +
      (s.phase === 'FINAL' ? '라운드 확정' : '채점 ' + summary[0] + ' / ' + summary[1]),
    cards(teams, (t) => {
      const row = d.scores.find((x) => x.teamNo === t);
      return (
        '<h2>' +
        t +
        '조　<small data-count="' +
        t +
        '">' +
        row.correct +
        '/' +
        row.total +
        '</small></h2>' +
        (d.entries[t] ?? [])
          .map(
            (e, i) =>
              '<div class="display-entry"><small>' +
              (i + 1) +
              '</small><span>' +
              esc(e.name) +
              '<small>' +
              esc(valueLabel(d.topic, e.value)) +
              (e.range.from !== e.range.to ? ' · ' + e.range.from + '~' + e.range.to + '번' : '') +
              '</small></span><b data-mark-id="' +
              e.id +
              '" class="' +
              (e.mark === 'O' ? 'is-o' : e.mark === 'X' ? 'is-x' : '') +
              '">' +
              (e.mark ?? '·') +
              '</b></div>',
          )
          .join('') +
        (s.phase === 'FINAL'
          ? '<p>원점수 ' + row.raw + ' · 감점 ' + row.deduction + '</p><strong>' + row.score + '점</strong>'
          : '')
      );
    }),
  );
}
let markingRound = null,
  audioContext;
function updateMarks(d) {
  let changed = false;
  for (const group of Object.values(d.entries))
    for (const entry of group) {
      const el = screen.querySelector('[data-mark-id="' + entry.id + '"]');
      if (el && el.textContent !== (entry.mark ?? '·')) {
        el.textContent = entry.mark ?? '·';
        el.className = entry.mark === 'O' ? 'is-o' : entry.mark === 'X' ? 'is-x' : '';
        if (!matchMedia('(prefers-reduced-motion: reduce)').matches)
          el.animate(
            [
              { opacity: 0.35, transform: 'scale(1.18)' },
              { opacity: 1, transform: 'scale(1)' },
            ],
            { duration: 240 },
          );
        changed = true;
      }
    }
  let marked = 0,
    total = 0;
  for (const row of d.scores) {
    screen.querySelector('[data-count="' + row.teamNo + '"]').textContent = row.correct + '/' + row.total;
    marked += row.marked;
    total += row.total;
  }
  screen.querySelector('.board-head p').textContent = currentRound(d) + '　·　채점 ' + marked + ' / ' + total;
  if (changed) chime(660);
}
function chime(frequency) {
  if (audioContext?.state === 'running') {
    const tone = audioContext.createOscillator(),
      gain = audioContext.createGain(),
      now = audioContext.currentTime;
    tone.frequency.value = frequency;
    gain.gain.setValueAtTime(0.045, now);
    gain.gain.exponentialRampToValueAtTime(0.001, now + 0.12);
    tone.connect(gain).connect(audioContext.destination);
    tone.start();
    tone.stop(now + 0.12);
  }
}
$('#sound').onclick = async () => {
  try {
    if (!audioContext) {
      audioContext = new AudioContext();
      await audioContext.resume();
    } else if (audioContext.state === 'running') await audioContext.suspend();
    else await audioContext.resume();
    const enabled = audioContext.state === 'running';
    $('#sound').textContent = enabled ? '효과음 끄기' : '효과음 켜기';
    $('#sound').setAttribute('aria-pressed', String(enabled));
  } catch {
    notice('이 브라우저에서 소리를 열 수 없어요.');
  }
};
function fitBoard() {
  const board = screen.querySelector('.board');
  if (!board || window.innerWidth < 681) return;
  board.style.zoom = '1';
  const ratio = screen.clientHeight / board.offsetHeight;
  // Rounded row borders can push a long list down by a few pixels after scaling.
  if (ratio > 0 && ratio < 1) board.style.zoom = String(ratio * .99);
}
new ResizeObserver(fitBoard).observe(screen);
function finalStandings(d) {
  const teams = cards(d.rows, r => {
    const breakdown = ['1', '2', '3'].map(g => {
      const points = d.games[g]?.find(x => x.teamNo === r.teamNo)?.points ?? 0;
      return `<div><span>게임 ${g}</span><b>${points}점</b></div>`;
    }).join('') + `<div class="extra-total"><span>추가 점수</span><b>+${d.extraPoints?.[r.teamNo] ?? 0}점</b></div>`;
    return `<h2><span>${r.rank}위</span> ${r.teamNo}조</h2>
      <div class="count">${r.score}<small>점</small></div>
      <small>종합 점수</small>
      <div class="score-breakdown">${breakdown}</div>`;
  });
  return board(
    '최종 순위', 'FINAL RANKING',
    '<div class="standings">' + teams + '</div>' + tieNote(d) +
      (d.method ? '<p class="muted">퀴즈 팀 집계　' + (d.method === 'MEAN' ? '평균' : '중앙값') + '</p>' : ''),
  );
}
function scoreTable(values, round, current) {
  const keys = Object.keys(values);
  const heading = keys.map(key => `<th class="${Number(key) === current ? 'active' : ''}">
    ${round ? key + 'R' : key === 'extra' ? '추가' : '게임 ' + key}</th>`).join('');
  const rows = teams.map(team => {
    let sum = 0;
    const cells = keys.map(key => {
      const score = values[key][team];
      sum += score ?? 0;
      return `<td class="${Number(key) === current ? 'active' : ''}">${score ?? '–'}</td>`;
    }).join('');
    return `<tr><th scope="row">${team}조</th>${cells}<td>${sum}</td></tr>`;
  }).join('');
  return `<table class="${round ? 'round-points' : 'game-points'}">
    <thead><tr><th>${round ? '라운드' : '순위점'}</th>${heading}<th>합계</th></tr></thead>
    <tbody>${rows}</tbody></table>`;
}

function scoreBand(s) {
  const { order, source, games, rounds, extraPoints } = s.board ?? {};
  const division = $('#division'), band = $('#score-band');
  const teamNames = start => order.slice(start, start + 2).map(t => t + '조').join(' · ');
  division.hidden = !order;
  division.innerHTML = order ? `<small>${esc(source)} 기준</small>
    <span>천국조 <b>${teamNames(0)}</b></span><span>연옥조 <b>${teamNames(2)}</b></span>` : '';
  band.hidden = !rounds && !games;
  if (band.hidden) {
    band.replaceChildren();
    return;
  }
  if (!rounds) {
    const keys = Object.keys(games);
    band.innerHTML = `<div class="game-strip${extraPoints ? ' with-extra' : ''}"><strong>종합 점수</strong>${teams.map(t => {
      const items = keys.map(g => '게임' + g + ' ' + games[g][t]).join(' · ') +
        (extraPoints ? ' · 추가 +' + extraPoints[t] : '');
      const sum = keys.reduce((total, g) => total + games[g][t], extraPoints?.[t] ?? 0);
      return `<div><b>${t}조</b><span>${items}</span><strong>합계 ${sum}점</strong></div>`;
    }).join('')}</div>`;
    return;
  }
  let aside = games ? scoreTable(extraPoints ? {...games, extra: extraPoints} : games, false) : '';
  if (s.scene === 'PLATFORM' && s.phase !== 'SKIPPED') {
    const running = s.phase === 'ROUND_RUNNING', ended = s.phase === 'ROUND_ENDED';
    const label = running ? '남은 시간' : ended ? '도전 종료' :
      s.phase === 'RESULTS_SHOWN' ? '성공 인원 공개' : '제한 시간';
    const value = running ? clockText(s.data.endsAt) : ended ? '00:00' :
      s.phase === 'RESULTS_SHOWN' ? s.data.number + ' R' : '01:00';
    aside = `<div class="round-time"><span>${label}</span>
      <b ${running ? 'data-clock="' + s.data.endsAt + '"' : ''}>${value}</b></div>`;
  }
  band.innerHTML = scoreTable(rounds, true, s.data.number) + aside;
}

function updateTime() {
  const timer = $('#score-band [data-clock]');
  if (!timer) return;
  const remaining = clockText(Number(timer.dataset.clock));
  if (timer.textContent !== remaining) timer.textContent = remaining;
  timer.classList.toggle('ending', remaining <= '00:10');
}

const qrImage = $('#qr');
const qrToggle = $('#qr-toggle');
const qrStatus = $('#qr-status');

function setQrSize() {
  const expanded = !qrToggle.hidden && (localQr || serverQr);
  qr.classList.toggle('large', expanded);
  qrToggle.setAttribute('aria-expanded', String(expanded));
  qrToggle.title = expanded ? '입장 QR 축소' : '입장 QR 확대';
}
function showQrStatus(label) {
  qrStatus.textContent = label;
  qrStatus.hidden = false;
  qrToggle.hidden = true;
  setQrSize();
}
function updateQr(url) {
  if (url !== qrUrl) {
    qrUrl = url;
    localQr = false;
    qrRetryAt = 0;
    showQrStatus(url ? '입장 QR 준비 중' : '입장 QR 연결 대기');
    if (!url) qrImage.removeAttribute('src');
  }
  if (!url || qrRetryAt > Date.now()) return;
  qrRetryAt = Infinity;
  qrImage.src = '/api/display/qr?u=' + encodeURIComponent(url);
}
qrImage.onload = () => {
  if (!qrUrl) return;
  qrStatus.hidden = true;
  qrToggle.hidden = false;
  setQrSize();
};
qrImage.onerror = () => {
  if (!qrUrl) return;
  showQrStatus('입장 QR 다시 연결 중');
  qrRetryAt = Date.now() + 2000;
};
let lastAward, hideAward;
function awardNotice(item) {
  const toast = $('#points-toast');
  if (!item) {
    toast.hidden = true;
    return;
  }
  if (lastAward === item.revision) return;
  lastAward = item.revision;
  clearTimeout(hideAward);
  toast.innerHTML = `<small>BONUS POINT</small><strong>${item.teams.map(t => t + '조').join(' · ')}</strong>
    <b>+${item.points}점</b>`;
  toast.hidden = false;
  chime(880);
  hideAward = setTimeout(() => { toast.hidden = true; }, 3000);
}

function render(s) {
  const d = s.data;
  awardNotice(s.board?.pointsNotice);
  if (s.board) delete s.board.pointsNotice;
  const collapse = d.drawKind === 'COLLAPSE_TEST';
  const drawing = collapse || d.drawKind === 'BONUS' || s.scene.startsWith('DRAW_');
  const checkingVoters = !drawing && s.scene.startsWith('VOTE_') && s.phase === 'READY';
  $('#stage-label').textContent = collapse ? testInfo(d).name + '　·　테스트' : drawing
    ? d.bonusNo
      ? '추가 경품 · ' + d.bonusNo + '회'
      : d.slot ? scenes['DRAW_' + d.slot] + ' / 6' : '행운의 시간'
    : checkingVoters
      ? '참가 인원 확인 중'
      : s.scene.startsWith('VOTE_') && !['REVEALED', 'ELECTION', 'APPOINTED'].includes(s.phase)
        ? '선택 ' + s.scene.at(-1) + '　·　' + phases[s.phase]
        : s.scene === 'ATTENDANCE' ? '출석체크　·　실시간 입장 현황' : scenes[s.scene] + '　·　' + (phases[s.phase] ?? s.phase);
  updateQr(s.qrUrl ?? null);
  if (shownScene !== s.scene || serverQr !== !!d.qrLarge) localQr = false;
  serverQr = !!d.qrLarge;
  setQrSize();
  const key = JSON.stringify(s);
  if (key === last) {
    if (s.phase === 'ROUND_RUNNING') updateTime();
    return;
  }
  const result = s.scene.startsWith('RESULT_') && s.phase === 'PUBLISHED';
  // Result cards and the running table each occupy their own slide.
  scoreBand(collapse || d.step || result || s.phase === 'CUMULATIVE' ? {} : s);
  if (s.phase === 'ROUND_RUNNING') updateTime();
  last = key;
  shownScene = s.scene;
  if (drawing) {
    markingRound = null;
    return renderDraw(screen, d, refreshDisplay, chime);
  }
  clearDraw();
  if (s.scene === 'SILENT_ORDER' && s.phase === 'MARKING' && d.entries) {
    if (markingRound === d.number && screen.querySelector('[data-mark-id]')) {
      updateMarks(d);
      return;
    }
    markingRound = d.number;
  } else markingRound = null;
  const slide = presentation(s);
  if (slide) screen.innerHTML = slide;
  else if (s.scene === 'LOBBY')
    screen.innerHTML =
      '<section class="opening"><span class="eyebrow">2026 청년 성탄 행사</span><h1 class="event-title" lang="en">THE STEPHEN\'S PLAN</h1><p>' +
      (s.qrUrl ? '입장 QR로 접속해 주세요.' : '참가자 입장을 준비하고 있습니다.') +
      '</p></section>';
  else if (checkingVoters) screen.innerHTML = centered('인원 확인 중', '잠시만 기다려 주세요.');
  else if (d.options) screen.innerHTML = prompt(s, d);
  else if (s.scene.startsWith('VOTE_'))
    screen.innerHTML =
      `<div class="screen-center">${voteTitle(s.scene)}<p>투표 시작을 기다려 주세요.</p></div>`;
  else if (s.phase === 'SKIPPED') screen.innerHTML = centered(d.number + '라운드 생략', '이 라운드는 점수에 포함되지 않습니다.');
  else if (s.scene === 'PLATFORM') screen.innerHTML = platform(s, d);
  else if (s.scene === 'SILENT_ORDER') screen.innerHTML = silent(s, d);
  else if (d.scope === 'final' && d.rows) screen.innerHTML = finalStandings(d);
  else
    screen.innerHTML = centered(
      scenes[s.scene],
      s.scene === 'QUIZ'
        ? '문제는 앞 화면에만 나옵니다. 연결이 끊기면 같은 번호로 다시 입장하세요.'
        : s.scene.startsWith('RESULT') || s.scene === 'FINAL'
          ? '순위를 집계하고 있습니다.'
          : '잠시 후 시작합니다.',
    );
  fitBoard();
}
$('#fullscreen').onclick = () =>
  document.fullscreenElement
    ? document.exitFullscreen()
    : document.documentElement.requestFullscreen().catch(() => notice('브라우저 전체 화면을 사용해 주세요.'));
qrToggle.onclick = async () => {
  if (serverQr) {
    try {
      const state = await api('/api/admin/state');
      if (state.qrLarge) await api('/api/admin/display/qr-toggle', 'POST', undefined, state.revision);
    } catch (error) {
      notice(error.message);
    }
  } else {
    localQr = !localQr;
    setQrSize();
  }
};
const refreshDisplay = poll(
  async () => render(await api('/api/display/state')),
  500,
  (e) => {
    if (e.status === 401 && last !== 'login') {
      last = 'login';
      clearDraw();
      updateQr(null);
      scoreBand({});
      screen.innerHTML = `<section class="opening"><h1 class="event-title" lang="en">THE STEPHEN'S PLAN</h1>
        <p>같은 브라우저에서 사회자 콘솔에 입장하면 빔 화면이 연결됩니다.</p>
        <a class="button" href="/admin" target="_blank" rel="noopener">사회자 콘솔 열기 ↗</a></section>`;
    } else if (e.status !== 401) notice('무대 연결을 다시 확인하고 있습니다.');
  },
);
