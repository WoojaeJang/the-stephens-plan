import { testInfo } from './test-games.js';
import { CollapseGame, remaining, roundMs, capacity, side } from '../luck/collapse.js';
import { serial } from './draw-shared.js';
import { esc } from './poll.js';

const colors = ['#78dfca', '#f0be70', '#8ebfff', '#ed8e96', '#c8a5ff', '#9fd37b', '#f6a778', '#73d6ed'];
const color = (ball) => colors[ball.id % colors.length];
const position = (x, y) => `translate(${x * 100}%, ${y * 100}%)`;

export function testResults({ survivors, survivorLimit, count, testGame }) {
  const { title, result, ranked } = testInfo({ testGame });
  const n = survivors.length;
  const columns = n <= 3 ? n : Math.ceil(Math.sqrt(n * 1.5));
  return `<section class="prize-card collapse-results-board">
    <div class="collapse-caption">${title}　 /　 테스트</div>
    <h1>최종 ${result} <strong>${n}명</strong></h1>
    <div class="collapse-finalists" style="--cols:${columns};--rows:${Math.ceil(n / columns)}">
      ${survivors.map((p, i) => `<article><small>${ranked ? (i + 1) + '위　·　' : ''}${p.teamNo ? p.teamNo + '조' : '미배정'}</small>
        <b>${esc(p.label)}</b></article>`).join('')}
    </div>
    <div class="collapse-foot">참가자 ${count}명　 /　 ${testGame === 'RPS' ? '최종 생존' : '지정 인원'} ${survivorLimit}명</div>
  </section>`;
}

export function mountCollapse(screen, rows, limit, report, chime) {
  const game = new CollapseGame(rows, limit);
  screen.innerHTML = `<section class="collapse-stage">
    <div class="collapse-arena" style="--side:${side}" aria-label="${side} × ${side} 발판">
      <div class="collapse-field"></div>
    </div>
    <aside class="collapse-rail">
      <header><div class="collapse-caption">THE COLLAPSE</div><h1>붕괴의 순간</h1>
        <div class="collapse-limit">최종 생존자 <b>${limit}명</b></div></header>
      <div class="collapse-pulse">
        <div><b class="collapse-round">ROUND 01 / ${remaining.length}</b><div class="collapse-status">시작 대기</div></div>
        <strong class="collapse-clock">05</strong>
        <div class="collapse-track"><i></i></div>
      </div>
      <div class="collapse-totals">
        <div>생존 인원<span><b class="collapse-left"></b> / ${rows.length}</span></div>
        <div>남은 발판<span><b class="collapse-count"></b> / ${capacity}</span></div>
      </div>
      <div class="collapse-log"></div>
    </aside>
  </section>`;
  const get = (part) => screen.querySelector('.collapse-' + part);
  const field = get('field'), clock = get('clock'), status = get('status'), log = get('log');
  const tiles = [], pieces = [];
  for (const cell of game.tiles) {
    const tile = document.createElement('div');
    tile.className = 'collapse-tile';
    tile.style.transform = position(cell % side, Math.floor(cell / side));
    field.append(tile);
    tiles.push(tile);
  }
  for (const ball of game.balls) {
    const piece = document.createElement('div');
    piece.className = 'collapse-piece';
    piece.style.setProperty('--ball', color(ball));
    piece.innerHTML = '<div><i></i><span></span></div>';
    piece.querySelector('span').textContent = ball.label;
    field.append(piece);
    pieces.push(piece);
  }
  // Long labels (e.g. names with a team suffix) must not push the marble off its tile.
  const labels = pieces.map(piece => piece.querySelector('span'));
  const resize = new ResizeObserver(() => {
    const width = pieces[0].clientWidth * 0.88;
    const widths = labels.map(label => label.offsetWidth);
    labels.forEach((label, i) => {
      label.style.transform = widths[i] > width ? 'scaleX(' + width / widths[i] + ')' : '';
    });
  });
  resize.observe(field);

  function place() {
    const cells = [...game.tiles];
    const xs = cells.map(cell => cell % side), ys = cells.map(cell => Math.floor(cell / side));
    const left = Math.min(...xs), top = Math.min(...ys);
    const width = Math.max(...xs) - left + 1, height = Math.max(...ys) - top + 1;
    const zoom = game.balls.length > 10 ? 1 : Math.min(2, side / Math.max(width, height));
    const center = (start, size) => 50 - (start + size / 2) * (100 / side) * zoom;
    field.style.transform = `translate(${center(left, width)}%, ${center(top, height)}%) scale(${zoom})`;
    const occupied = new Set(game.balls.map(ball => ball.cell));
    for (const cell of cells) tiles[cell].classList.toggle('occupied', occupied.has(cell));
    for (const ball of game.balls) {
      const piece = pieces[ball.id];
      const target = position(ball.cell % side, Math.floor(ball.cell / side));
      if (piece.style.transform && piece.style.transform !== target && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
        // Keep the board readable while long paths cross.
        labels[ball.id].animate([{ opacity: 1 }, { opacity: 0, offset: 0.2 },
          { opacity: 0, offset: 0.8 }, { opacity: 1 }], 800);
      }
      piece.style.transform = target;
    }
  }

  function totals(dropped) {
    get('left').textContent = game.balls.length;
    get('count').textContent = game.tiles.size;
    const last = game.balls.length <= 10;
    if (!last && game.round === 1) {
      log.innerHTML = '<b>생존 규칙</b><p>5초마다 발판이 무너집니다.<br>생존자는 판 전체의 빈칸으로<br>한 칸에 한 명씩 이동합니다.</p>';
      return;
    }
    if (!last && !dropped.length) {
      log.innerHTML = '<b>전원 생존</b><p>이번에는 모두 살아남았습니다.</p>';
      return;
    }
    const list = last ? game.balls : dropped;
    log.innerHTML = `<b>${last ? '생존자' : '이번 라운드 탈락'}　${list.length}명</b><ul></ul>`;
    for (const ball of list.slice(0, 10)) {
      const li = document.createElement('li');
      li.style.setProperty('--ball', color(ball));
      li.textContent = ball.label;
      log.lastElementChild.append(li);
    }
    if (list.length > 10) log.lastElementChild.lastElementChild.textContent = '외 ' + (list.length - 9) + '명';
  }

  let timer, done;
  function startRound(startTime) {
    const round = 'ROUND ' + serial(game.round) + ' / ' + remaining.length;
    get('round').textContent = round;
    status.textContent = '다음 붕괴까지';
    report(`${round} · 생존 ${game.balls.length}명 · 발판 ${game.tiles.size}개`);
    const bar = get('track').firstElementChild;
    bar.getAnimations().forEach((animation) => animation.cancel());
    bar.animate([{ transform: 'scaleX(1)' }, { transform: 'scaleX(0)' }],
      { duration: roundMs, delay: startTime - performance.now(), fill: 'forwards' });
    function tick() {
      const ms = startTime + roundMs - performance.now();
      const seconds = Math.max(0, Math.ceil(ms / 1000));
      clock.textContent = serial(seconds);
      if (seconds === 0) return collapse();
      if (seconds <= 2) {
        const danger = seconds === 1;
        status.textContent = game.dropping.size + '칸 붕괴 임박';
        get('pulse').classList.add('warning');
        for (const cell of game.dropping) tiles[cell].classList.add(danger ? 'danger' : 'unstable');
        if (game.balls.length <= 5) chime?.(danger ? 540 : 380);
      }
      timer = setTimeout(tick, Math.max(4, ms - (seconds - 1) * 1000));
    }
    tick();
  }

  function collapse() {
    const at = performance.now();
    const dropped = game.balls.filter((b) => game.dropping.has(b.cell));
    for (const cell of game.dropping) tiles[cell].className = 'collapse-tile fallen';
    for (const ball of dropped) pieces[ball.id].classList.add('fallen');
    game.advance();
    chime?.(130);
    timer = setTimeout(() => {
      if (game.finished) return done(game.balls.map(ball => ball.token));
      get('pulse').classList.remove('warning');
      place();
      totals(dropped);
      startRound(at);
    }, 500);
  }

  place();
  totals([]);
  return {
    start(finish) {
      done = finish;
      startRound(performance.now());
    },
    destroy() {
      clearTimeout(timer);
      resize.disconnect();
    },
  };
}
