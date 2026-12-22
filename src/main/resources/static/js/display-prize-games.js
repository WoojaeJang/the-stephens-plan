import { mountArena } from './display-arena.js';
import { BlackHole } from '../luck/prize-games.js';
import { esc } from './poll.js';
import { serial } from './draw-shared.js';
import { challenges, testInfo, prizeRules } from './test-games.js';
import { mountChallenge } from './display-challenge.js';

const colors = ['#69d6cd', '#deb582', '#89b8fa', '#f299ac', '#b1a4f5', '#9cd07c', '#e99468'];
const color = i => colors[i % colors.length];
const sequence = n => Array.from({ length: n }, (_, i) => i);
const label = name => `<span class="lot-name"><span>${esc(name)}</span></span>`;

export function mountPrizeGame(screen, rows, limit, report, chime, testGame, slot) {
  const seats = rows;
  const index = new Map(seats.map((p,i) => [p.id,i]));
  const game = testInfo({ testGame });
  const competition=slot===2;
  const target=competition ? '참가' : slot ? '진출' : game.result;
  screen.innerHTML = `<section class="collapse-stage lot-stage">
    <div class="collapse-arena lot-field lot-${testGame}" aria-label="${game.name}"></div>
    <aside class="collapse-rail">
      <header><div class="collapse-caption">${game.title}</div><h1>${game.name}</h1>
        <div class="collapse-limit">${target} 인원 <b>${limit}명</b></div></header>
      <div class="collapse-pulse">
        <div><b class="collapse-round">STANDBY</b><div class="collapse-status">시작 대기</div></div>
        <strong class="collapse-clock">—</strong>
        <div class="collapse-track"><i></i></div>
      </div>
      <div class="collapse-totals"></div>
      <div class="collapse-log"><b>게임 방법</b><p>${slot ? prizeRules[testGame] : game.rule}</p></div>
    </aside></section>`;
  const get = selector => screen.querySelector(selector);
  const field = get('.lot-field'), clock = get('.collapse-clock'), meter = get('.collapse-track i');
  const log = get('.collapse-log');
  let finishTimer, complete, ended = false, lastReport;
  function status(phase, message, summary = message) {
    get('.collapse-round').textContent = phase;
    get('.collapse-status').textContent = message;
    if (lastReport !== summary) report(game.name + ' · ' + summary, phase === 'FINALE');
    lastReport = summary;
  }
  function totals(first, left, second, right) {
    get('.collapse-totals').innerHTML =
      `<div>${first}<span><b class="collapse-left">${left}</b></span></div>
       <div>${second}<span><b>${right}</b></span></div>`;
  }
  function list(title, ids, ranked = false) {
    const more = ids.length > 10 ? '　외 ' + (ids.length - 10) + '명' : '';
    log.innerHTML = `<b>${title}</b><ul class="${ranked ? 'lot-ranked' : ''}">${ids.slice(0, 10).map((id, i) =>
      `<li style="--ball:${color(id)}">${ranked ? i + 1 + '위　' : ''}${esc(seats[id].label)}</li>`).join('')}</ul>${more ? '<small>' + more + '</small>' : ''}`;
  }
  function progress(text, fraction) {
    clock.textContent = text;
    meter.style.transform = 'scaleX(' + Math.max(0, Math.min(1, fraction)) + ')';
  }
  function finish(winners) {
    if (ended) return;
    ended = true;
    if (competition) {
      status('FINALE','종목 집계 중');
      complete(winners.map(i=>seats[i].token));
      return;
    }
    status('FINALE', slot ? '진출자 확정' : winners.length ? '당첨자 확정' : '당첨자 없음');
    // Keep the last crossing times visible until the winner card appears.
    if (testGame !== 'ESCAPE') list((slot ? '다음 단계 진출 ' : '최종 당첨 ') + winners.length + '명', winners, game.ranked && winners.length <= 5);
    chime(880);
    finishTimer = setTimeout(() => complete(winners.map(i => seats[i].token)), 1800);
  }
  const ui = { competition, testGame, field, seats, index, limit, chime, status, totals, list, log, progress, finish, color };
  const adapter = challenges.includes(testGame) ? mountChallenge(ui) : ({ GATE: gates, RACE: race, BLACK_HOLE: blackHole }[testGame] ?? mountArena)(ui);
  // Fit duplicate names with team suffixes without changing the board layout.
  function fit(boxes) {
    const ratios = boxes.map(box => Math.min(1, box.clientWidth / box.firstElementChild.offsetWidth));
    boxes.forEach((box, i) => box.firstElementChild.style.transform = 'scaleX(' + ratios[i] + ')');
  }
  const resize = new ResizeObserver(entries => fit(entries.map(entry => entry.target)));
  const boxes = [...field.querySelectorAll('.lot-name')];
  fit(boxes);
  boxes.forEach(box => resize.observe(box));

  return {
    start(done) {
      complete = done;
      adapter.start?.();
    },
    finishTail() {
      if (testGame === 'TAIL' && complete && !ended) adapter.finishTail();
    },
    update(board) {
      if (ended || !board) return;
      if (!board.challenge && board.phase !== 'REVEAL') {
        const seconds = Math.ceil(board.remainingMs / 1000);
        const duration = board.phase === 'READY' ? 3 : testGame === 'GATE' ? 15 : 30;
        progress(serial(seconds), board.remainingMs / (duration * 1000));
      }
      adapter.update?.(board);
      if (board.phase === 'DONE') finish(board.winners.map(id => index.get(id)));
    },
    destroy() {
      clearTimeout(finishTimer);
      resize.disconnect();
      adapter.destroy?.();
    },
  };
}

// One persistent nameplate per guest. Lane zero is the waiting area below the doors.
function gates({ field, seats, index, status, totals, chime, list, log, progress }) {
  const doorCount = seats.length > 9 ? 4 : seats.length > 3 ? 3 : 2;
  field.innerHTML = `<div class="lot-doors"></div><div class="lot-lines"></div>
    <div class="lot-waiting"><strong></strong></div>
    <div class="lot-guests">${seats.map(({label: name}) =>
      `<div class="lot-guest"><b></b>${label(name)}</div>`).join('')}</div>`;
  const doors = field.querySelector('.lot-doors');
  const lanes = field.querySelector('.lot-lines');
  const waiting = field.querySelector('.lot-waiting');
  const guests = [...field.querySelectorAll('.lot-guest')];
  const instructions = log.innerHTML;
  let round, phase, lines, shown, layer, counts;

  // Use field-relative coordinates so a card can cross the entire stage in one transition.
  function place(ids, door, center, top, width, cols, step) {
    const pitch = Math.min(15, width / cols);
    const cardWidth = pitch * 0.95, cardHeight = step * 0.9;
    ids.forEach((id, i) => {
      const el = guests[index.get(id)];
      const row = Math.floor(i / cols);
      const rowSize = Math.min(cols, ids.length - row * cols);
      const x = center + (i % cols - (rowSize-1)/2) * pitch;
      const y = top + (row + 0.5) * step;
      el.dataset.door = door;
      el.firstElementChild.textContent = door || '?';
      el.classList.toggle('compact',cardWidth < 9);
      el.style.setProperty('--ink',door ? color(door-1) : '#9caec4');
      el.style.width = cardWidth + 'cqw';
      el.style.height = cardHeight + 'cqh';
      el.style.fontSize = `min(2.65cqh,${cardHeight*0.6}cqh,${cardWidth*0.235}cqw)`;
      el.style.transform = `translate(calc(${x}cqw - 50%),calc(${y}cqh - 50%))`;
    });
  }

  function layout() {
    const pending = lines[0].length;
    const waitCols = Math.max(9,Math.ceil(Math.sqrt(pending * 1.6)));
    const waitRows = Math.ceil(pending / waitCols);
    const waitStep = Math.min(5.5,29 / Math.max(1,waitRows));
    const waitTop = pending ? 98 - waitStep*waitRows - 5 : 99;
    waiting.hidden = !pending;
    waiting.style.top = waitTop + '%';
    waiting.firstElementChild.textContent = '선택 대기　' + pending + '명';
    place(lines[0],0,50,waitTop+4.6,97,waitCols,waitStep);
    lanes.style.bottom = (101 - waitTop) + '%';
    const width = 100 / (lines.length-1), space = waitTop - 43;
    for (let door=1; door<lines.length; door++) {
      const ids = lines[door];
      if (!ids.length) continue;
      // Pack a popular door more tightly without shrinking the other queues.
      const cols = Math.max(Math.min(Math.floor(width/10),Math.ceil(Math.sqrt(ids.length/2))),
        Math.round(Math.sqrt(ids.length * width / (space * 2.1))));
      const step = Math.min(6.25,space / Math.ceil(ids.length/cols));
      place(ids,door,(door-0.5)*width,42,width-1.3,cols,step);
    }
    counts = lines.map(ids => ids.length);
  }

  function setup(count, players) {
    doors.innerHTML = sequence(count).map((i) =>
      `<div class="lot-gate" style="--ink:${color(i)}">
        <div class="lot-arch"><b></b><i></i><i></i><em>${i+1}</em></div>
        <strong>${i+1}번　·　0명</strong>
      </div>`).join('');
    lanes.innerHTML = sequence(count).map(i => `<i style="--ink:${color(i)}"></i>`).join('');
    const active = new Set(players);
    lines = sequence(count+1).map(() => []);
    guests.forEach((el, i) => {
      el.hidden = !active.has(seats[i].id);
      el.className = 'lot-guest';
      el.style.zIndex = '';
      if (!el.hidden) lines[0].push(seats[i].id);
    });
    shown = layer = 0;
    log.innerHTML = instructions;
    layout();
  }

  function move(b) {
    let changed = false;
    // Keep the order of arrivals within each queue, even when the server sends a new snapshot.
    for (const id of b.players) {
      const el = guests[index.get(id)];
      const was = Number(el.dataset.door), next = b.positions[id] ?? 0;
      if (was === next) continue;
      el.style.zIndex = ++layer;
      const oldLine = lines[was], slot = oldLine.indexOf(id);
      // Fill a vacancy in the waiting area with one card instead of sliding the whole crowd.
      if (!was && slot < oldLine.length-1) oldLine[slot] = oldLine.pop();
      else oldLine.splice(slot,1);
      lines[next].push(id);
      changed = true;
    }
    if (changed) layout();
    return changed;
  }

  setup(doorCount, seats.map(p => p.id));
  totals('참가 인원', seats.length + '명', '선택 시간', '15초');
  return { update(b) {
    if (b.phase === 'DONE') return;
    const title = 'ROUND ' + serial(b.round);
    if (round !== b.round) {
      if (round != null) setup(b.doors,b.players);
      round = b.round;
    }
    if (phase !== b.phase) {
      phase = b.phase;
      if (phase === 'READY') status(title, '선택 준비');
      if (phase === 'OPEN') {
        status(title, '휴대폰으로 문 선택');
        chime(660);
      }
      if (phase === 'REVEAL') {
        const auto = b.assigned.map(id => index.get(id));
        auto.forEach(i => guests[i].classList.add('auto'));
        status(title, auto.length ? '무작위 배정' : '선택 마감');
        if (auto.length) list('무작위 배정 ' + auto.length + '명', auto);
      }
    }
    const moved = move(b);
    // A late poll may include both the final positions and the first result. Show movement first.
    const open = moved ? 0 : b.opened;
    if (phase === 'REVEAL') progress(open ? '✦' : '00', open / b.doors);
    for (let i = 0; i < b.doors; i++) {
      const gate = doors.children[i];
      const trap = b.danger.includes(i+1);
      const desc = i < open ? (trap ? '탈락' : '통과') : counts[i+1] + '명';
      gate.querySelector('strong').textContent = (i+1) + '번　·　' + desc;
      if (i < open && i >= shown) {
        gate.classList.add(trap ? 'trap' : 'safe');
        gate.querySelector('b').textContent = trap ? '×' : '✦';
        chime(trap ? 155 : 740);
      }
    }
    if (!open) {
      totals('선택 대기', counts[0] + '명', '배치 완료', b.players.length - counts[0] + '명');
      return;
    }
    if (shown === open) return;
    shown = open;
    const out = b.dropped.filter(id => b.positions[id] <= open);
    const rescued = b.players.filter(id => b.positions[id] <= open &&
      b.danger.includes(b.positions[id]) && !b.dropped.includes(id));
    out.forEach(id => guests[index.get(id)].classList.add('lost'));
    rescued.forEach(id => guests[index.get(id)].classList.add('saved'));
    status(title, rescued.length ? '인원 초과 · 무작위 구제' : '선택 결과 공개');
    totals('남은 인원', b.players.length - out.length + '명', '이번 탈락', out.length + '명');
    if (rescued.length) list('무작위 구제 ' + rescued.length + '명', rescued.map(id => index.get(id)));
    else list('이번 탈락 ' + out.length + '명', out.map(id => index.get(id)));
  }};
}

function race({ field, seats, index, status, chime, totals, list }) {
  const cols = Math.min(4, Math.ceil(seats.length / 22));
  field.style.setProperty('--pace', Math.min(1, 22 * cols / seats.length));
  field.style.setProperty('--lanes', Math.ceil(seats.length / cols));
  field.innerHTML = `<div class="lot-start"><b>START</b><i></i><strong>100 M</strong><i></i><b>FINISH</b></div>
    <div class="lot-tracks">${seats.map(({ label: name }, i) =>
      `<div class="lot-lane" style="--ink:${color(i)}"><b>${serial(i+1)}</b>${label(name)}
         <div><i><em></em></i></div>
       </div>`).join('')}</div>`;
  const lanes = field.querySelectorAll('.lot-lane');
  const runners = field.querySelectorAll('.lot-lane i');
  totals('참가 인원', seats.length + '명', '결승선 통과', '0명');
  let previous = '';
  return { update(b) {
    if (b.phase === 'READY') return status('100 M', '출발 준비');
    const distance = id => b.positions[id] || 0;
    const order = [...b.players].sort((a,bid) => distance(bid) - distance(a));
    const arrivals = order.filter(id => distance(id) === 100);
    const top = order.filter(id => distance(id) > 0).slice(0, 5);
    if (b.phase === 'OPEN') {
      status('100 M', '휴대폰에서 뛰기');
      if (top.length && previous !== top.join()) {
        list('실시간 순위　TOP ' + top.length, top.map(id => index.get(id)), true);
        previous = top.join();
      }
    }
    seats.forEach(({id},i) => {
      const value = distance(id);
      runners[i].style.transform = 'translateX(' + value + '%)';
      lanes[i].classList.toggle('leading', id === top[0]);
      const won = value === 100 || b.winners.includes(id);
      if (won && !lanes[i].classList.contains('won')) chime(740);
      lanes[i].classList.toggle('won', won);
    });
    totals('선두 거리', (distance(order[0])) + 'm', '결승선 통과', arrivals.length + '명');
  }};
}

function blackHole({ field, seats, limit, chime, status, totals, list, progress, finish }) {
  const sim = new BlackHole(seats.length, limit, field.clientWidth / field.clientHeight || 1.4);
  field.innerHTML = `<div class="lot-galaxy"></div><div class="lot-hole"><i></i></div>
    ${seats.map(({label: name}, i) => `<div class="lot-star" style="--ink:${color(i)}">${label(name)}</div>`).join('')}`;
  const nodes = field.querySelectorAll('.lot-star'), hole = field.querySelector('.lot-hole');
  let ticker, last = 0;
  const history = [];
  function draw() {
    hole.style.transform = 'translate(-50%,-50%) scale(' + (sim.radius * 2 / sim.height) + ')';
    for (const star of sim.stars) {
      const node = nodes[star.id];
      node.style.transform = `translate(${(star.x - sim.size) * 50 / sim.size}%,${(star.y - sim.size) * 50 / sim.size}%)`;
      // The name can overhang the points of the star. Compress only the overhang at a wall.
      const room = Math.min(star.x, sim.width - star.x) / (sim.size * 1.48);
      node.firstElementChild.style.transform = room < 1 ? 'scaleX(' + room + ')' : '';
    }
  }
  function resize() {
    // Use the new physical playing field for reflection and contact after a window resize.
    const width = sim.height * field.clientWidth / field.clientHeight;
    if (!Number.isFinite(width) || width < 100) return;
    for (const star of sim.stars) {
      star.x = sim.size + (star.x - sim.size) * (width - 2*sim.size) / (sim.width - 2*sim.size);
    }
    sim.width = width;
    sim.max = Math.hypot(width, sim.height) / 2;
    field.style.setProperty('--diameter', sim.size * 200 / sim.height + 'cqh');
    draw();
  }
  const observer = new ResizeObserver(resize);
  observer.observe(field);
  resize();
  function stats() {
    const n = sim.stars.length;
    totals('생존한 별', n + '개', '흡수된 별', seats.length - n + '개');
    progress(serial(n), (n - limit) / (seats.length - limit));
    if (history.length) list('최근 흡수된 별', history);
  }
  stats();
  return {
    start() {
      const start = performance.now();
      status('SURVIVORS', '블랙홀 확장 중');
      function frame(now) {
        if (now - last >= 1000 / 60 - 1) {
          last = now;
          const lost = sim.advance((now - start) / 1000);
          draw();
          if (lost.length) {
            for (const id of lost) nodes[id].classList.add('absorbed');
            history.unshift(...lost);
            history.length = Math.min(history.length, 10);
            stats();
            chime(280);
          }
          if (sim.finished) {
            sim.stars.forEach(p => nodes[p.id].classList.add('gold'));
            return finish(sim.stars.map(p => p.id));
          }
        }
        ticker = requestAnimationFrame(frame);
      }
      ticker = requestAnimationFrame(frame);
    },
    destroy() { cancelAnimationFrame(ticker); observer.disconnect(); },
  };
}
