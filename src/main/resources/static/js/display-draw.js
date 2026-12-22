import { introduction, seriesCard } from './display-series.js';
import { testInfo, timedChallenge } from './test-games.js';
import { mountRps } from './display-rps.js';
import { mountPrizeGame } from './display-prize-games.js';
import { api, esc } from './poll.js';
import { channelName, readyKey, drawLabel, serial, courses, courseName, finished } from './draw-shared.js';
import { mountCollapse, testResults } from './display-collapse.js';
import { capacity } from '../luck/collapse.js';

const channel = new BroadcastChannel(channelName);
let active, lastCard;

function signal(view, type) {
  if (view !== active) return;
  view.type = type;
  channel.postMessage({ type, key: view.key, displayId: view.displayId, runId: view.runId, roundInfo: view.roundInfo });
}

export function clearDraw() {
  if (!active) return;
  signal(active, 'leave');
  clearInterval(active.heartbeat);
  clearTimeout(active.retryTimer);
  active.adapter?.destroy?.();
  active.frame?.remove();
  active = null;
}
window.addEventListener('pagehide', clearDraw);

function title(d) {
  return d.bonusNo ? '추가 경품' : '행운의 시간';
}
function courseLabel(d) {
  if (d.courseIndex == null) return '';
  return (d.courseIndex < 4 ? 'COURSE ' : '') + courseName(d.courseIndex);
}

function announcement(d) {
  const won = d.winner != null;
  const test = d.drawKind === 'COLLAPSE_TEST';
  if (test && d.survivors?.length > 1) return testResults(d);
  const game = test && testInfo(d);
  const titleText = test ? game.name : title(d);
  const name = d.noWinner ? '당첨자 없음' : won ? esc(d.winner) : titleText;
  const caption = test ? game.title + '　 /　 테스트' : drawLabel(d) + '　 /　 ' + (won ? titleText : 'PRIZE DRAW');
  const headline = test ? (won ? (game.result === '생존' ? '최후의 생존자' : '최종 당첨자') : game.title) : (won ? 'WINNER' : 'LUCKY DRAW');
  const foot = test ? '최종 ' + game.result + ' ' + (d.noWinner ? 0 : d.survivors?.length ?? d.survivorLimit) + '명　 /　 참가자' :
    courseLabel(d) + (d.courseIndex != null ? '　 /　 ' : '') + '추첨 대상';
  const sub = d.noWinner ? (d.testGame === 'UNIQUE' ? '단독으로 선택한 숫자가 없습니다.' : '제출된 기록이 없습니다.') : won
    ? d.winnerTeamNo
      ? d.winnerTeamNo + '조'
      : '당첨'
    : d.reviewOnly
      ? '다시보기'
      : d.count === 1
        ? '단독 당첨 확인 중'
        : !d.count
          ? '명단 준비 중'
          : test ? capacity + '명 이하로 선택해 주세요' : '코스 선택 대기';
  return `<section class="prize-card ${won ? 'prize-won' : ''}">
    <div class="prize-halo"></div>
    <div class="prize-caption">${d.reviewOnly ? 'REPLAY　·　' : ''}${caption}</div>
    <div class="prize-emblem" aria-hidden="true">✦</div>
    <div class="prize-title">${headline}</div>
    <h1>${name}</h1><p>${sub}</p>
    <div class="prize-foot">${foot} ${d.count}명</div>
  </section>`;
}

function showStatus(view, message) {
  if (view !== active) return;
  view.status.textContent = message;
}

async function submit(view, attempt = 0) {
  if (view !== active || view.sending || !view.body) return;
  if (view.board) view.board.hidden = true;
  signal(view, 'saving');
  showStatus(view, '결과 저장 중');
  view.sending = true;
  try {
    await api('/api/display/draws/' + view.drawId + '/result', 'PUT', view.body);
    view.refresh();
  } catch (e) {
    if (view !== active) return;
    view.refresh();
    if (e.status === 400 || e.status === 409) {
      signal(view, 'error');
      showStatus(view, '진행 상태 확인 중');
    } else if (attempt < 3) {
      view.retryTimer = setTimeout(() => submit(view, attempt + 1), 1000 * 2 ** attempt);
    } else {
      signal(view, 'retry');
      showStatus(view, '저장 재연결 대기');
    }
  } finally {
    view.sending = false;
  }
}
channel.onmessage = ({ data }) => {
  if (data?.type === 'prepare' && active?.type === 'error' && !active.started && data.key === active.key)
    active.prepareCourse?.();
  if (data?.type === 'resend' && active?.type === 'retry' && data.runId === active.body.runId) submit(active);
  if (data?.type === 'finish-tail' && active?.type === 'running' && active.runId &&
      data.target === active.displayId && data.runId === active.runId)
    active.adapter.finishTail?.();
};

function mount(screen, d, refresh, chime) {
  const rows = d.entries.map(({ id, label }, i) => ({ id, token: 'B' + i, label }));
  const view = (active = {
    key: readyKey(d),
    drawId: d.drawId,
    displayId: d.drawState === 'RUNNING' && d.live ? d.displayId : crypto.randomUUID(),
    lookup: new Map(rows.map(row => [row.token, row.id])),
    refresh,
  });
  view.heartbeat = setInterval(() => signal(view, view.type), 1000);
  signal(view, 'loading');
  if (d.testGame === 'RPS') {
    view.adapter = mountRps(screen, rows, d.rpsRules, chime, !!d.step);
    signal(view, 'ready');
    return;
  }
  if (d.step && d.slot === 2 && d.drawState === 'READY') {
    screen.innerHTML = introduction(d);
    view.intro = true;
    signal(view,'ready');
    return;
  }
  if (d.testGame) {
    const mountGame = d.testGame === 'COLLAPSE' ? mountCollapse : mountPrizeGame;
    view.adapter = mountGame(screen, rows, d.survivorLimit, (message, finishing) => {
      view.roundInfo = message;
      signal(view, finishing ? 'finishing' : 'running');
    }, chime, d.testGame, d.step ? d.slot : null);
    view.status = screen.querySelector('.collapse-status');
    signal(view, 'ready');
    return;
  }
  screen.innerHTML = `<section class="prize-stage">
    <div class="prize-track"><iframe title="경품 추첨 코스"></iframe></div>
    <aside class="prize-rail">
      <div class="prize-kicker">${drawLabel(d)}　/　${title(d)}</div>
      <h2><span>COURSE</span> ${d.courseIndex < 4 ? serial(d.courseIndex + 1) : '<span>· 연결</span>'}</h2>
      <div class="prize-course">${courses[d.courseIndex]}</div>
      <div class="prize-count">추첨 대상　<b>${d.count}명</b></div>
      <div class="prize-distance"><span>진행률</span><strong>0%</strong></div>
      <div class="prize-meter"><i></i></div>
      <div class="prize-status" role="status">출발선 준비 중</div>
      <section class="prize-leaders" hidden>
        <h3>실시간 순위 <span>TOP ${Math.min(5, d.count)}</span></h3>
        <ol>${d.entries.slice(0, 5).map((_, i) => `<li><b>${i + 1}</b><i></i><span></span></li>`).join('')}</ol>
      </section>
    </aside></section>`;
  const frame = screen.querySelector('iframe');
  view.frame = frame;
  view.board = screen.querySelector('.prize-leaders');
  view.status = screen.querySelector('.prize-status');
  const percent = screen.querySelector('.prize-distance strong');
  const meter = screen.querySelector('.prize-meter i');
  const { board } = view;
  const places = board.querySelectorAll('li');
  const updateStandings = (leaders) => {
    if (view !== active) return;
    if (board.hidden) board.hidden = false;
    leaders.forEach(({ label, color }, i) => {
      const row = places[i];
      const name = row.lastElementChild;
      if (name.textContent !== label) name.textContent = label;
      row.style.setProperty('--ball', color);
    });
  };
  view.prepareCourse = (retry = false) => {
    if (view !== active || view.started) return;
    view.retried = retry;
    showStatus(view, retry ? '코스 다시 준비 중' : '출발선 준비 중');
    signal(view, 'loading');
    frame.src = '/luck/index.html';
  };
  frame.onload = async () => {
    if (view !== active || view.started) return;
    try {
      const adapter = frame.contentWindow.luck;
      const count = await adapter.prepare(d.courseIndex, rows, (n) => {
        percent.textContent = n + '%';
        meter.style.width = n + '%';
      }, updateStandings);
      if (view !== active) return;
      if (count !== d.count) throw new Error('명단 확인 필요');
      view.adapter = adapter;
      showStatus(view, '출발 대기');
      signal(view, 'ready');
    } catch (error) {
      if (view !== active || view.started) return;
      console.warn('룰렛 코스 준비 실패', error);
      if (!view.retried) {
        view.retryTimer = setTimeout(() => view.prepareCourse(true), 500);
        return;
      }
      signal(view, 'error');
      showStatus(view, '코스 재선택 대기');
    }
  };
  view.prepareCourse();
}

export function renderDraw(screen, d, refresh, chime) {
  const test = !!d.testGame;
  if (d.step && d.step !== 'READY') {
    clearDraw();
    const key = JSON.stringify([d.drawId,d.step,d.number,d.selected,d.winner,d.reviewOnly]);
    if (lastCard !== key || !screen.querySelector('.series-display')) {
      lastCard = key;
      screen.innerHTML = seriesCard(d);
      if (!d.reviewOnly) chime(d.step==='FIRST' || d.step==='DONE' ? 1046 : 660);
    }
    return;
  }
  if (d.reviewOnly || finished(d) || (test ? d.count > capacity : d.courseIndex == null) ||
      d.count < (d.testGame === 'RPS' || d.step && d.slot === 2 ? 1 : 2)) {
    clearDraw();
    const key = JSON.stringify([d.drawId, d.setupVersion, d.reviewOnly, d.winner, d.survivors, d.noWinner, d.courseIndex, d.count]);
    if (lastCard !== key || !screen.querySelector('.prize-card')) {
      lastCard = key;
      screen.innerHTML = announcement(d);
    }
    return;
  }
  lastCard = null;
  if (active && active.key !== readyKey(d)) clearDraw();
  if (d.drawState !== 'RUNNING') {
    if (!active) mount(screen, d, refresh, chime);
    return;
  }
  // Server-controlled rounds can resume on a reloaded projector without a local simulation.
  if (d.testGame === 'RPS') {
    if (!active) mount(screen, d, refresh, chime);
    if (d.live) {
      active.adapter.update(d.live);
      signal(active, 'running');
    }
    return;
  }
  if (active?.intro && active.displayId === d.displayId) clearDraw();
  if (!active && d.live) {
    // Selections and the timer live on the server, so a refreshed projector can finish this run.
    mount(screen, d, refresh, chime);
  }
  if (!active || active.displayId !== d.displayId) {
    clearDraw();
    screen.innerHTML =
      '<section class="screen-center"><h1>추첨 진행 중</h1><p>담당 빔에서 결과를 기다리고 있습니다.</p></section>';
    return;
  }
  const view = active;
  if (view.started || !view.adapter) {
    if (!view.body) view.adapter?.update?.(d.live);
    return;
  }
  view.started = true;
  view.runId = d.runId;
  signal(view, 'running');
  showStatus(view, '추첨 진행 중');
  view.adapter.start((result) => {
    if (view !== active || view.body) return;
    const ids = (test ? result : [result]).map(token => view.lookup.get(token));
    if ((!ids.length && !timedChallenge(d.testGame) && !(d.slot===2 && d.step)) || ids.some(id => id == null)) {
      signal(view, 'error');
      return showStatus(view, '당첨 구슬 확인 필요');
    }
    const selected = test ? { survivorIds: ids } : { participantId: ids[0] };
    view.body = { runId: d.runId, displayId: view.displayId, ...selected };
    submit(view);
  });
  view.adapter.update?.(d.live);
}
