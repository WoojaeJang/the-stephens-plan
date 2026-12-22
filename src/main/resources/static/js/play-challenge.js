import { challengeClock, testInfo } from './test-games.js';

const instructions = {
  STRIKE: ['중앙을 노리세요', '내 구슬을 아래로 당겼다 놓으세요.'],
  STOPWATCH: ['목표 7.77초', '버튼을 꾹 눌렀다가 목표 시간에 손을 떼세요.'],
  GREED: ['언제 챙길까요?', '기다릴수록 점수가 올라가요. 금고가 먼저 터지면 이번 판은 0점이에요.'],
  UNIQUE: ['혼자 고를 숫자는?', '1~50 중 혼자 고를 가장 작은 수를 찾으세요.'],
  TERRITORY: ['별을 놓을 곳은?', '각 지점은 가장 가까운 별의 땅이 됩니다.'],
};

function controls(kind) {
  switch (kind) {
    case 'STRIKE':
      return `<h1>구슬을 당겼다 놓으세요</h1>
        <svg class="pull-pad" viewBox="0 0 300 288" aria-label="중앙 구슬을 아래로 당겨 방향과 힘 설정">
          <defs><radialGradient id="shot-ink" cx="35%" cy="25%" r="75%"><stop stop-color="white"/>
          <stop offset=".4" stop-color="#ffd27f"/><stop offset="1" stop-color="#96562b"/></radialGradient></defs>
          <g stroke="#537591" fill="none"><circle cx="150" cy="145" r="123"/>
          <path d="M150 16V272M20 145H280" stroke-dasharray="4 6"/>
          <circle cx="150" cy="145" r="86" stroke-dasharray="2 5"/></g>
          <g fill="#ffd48b" font-size="12" text-anchor="middle"><text x="150" y="18">중앙</text><text x="150" y="280">↓ 당기기</text></g>
          <line id="sling" x1="150" y1="145" x2="150" y2="145" stroke="#f1bf83" stroke-width="4"/>
          <path id="flight" stroke="#75ffdb" stroke-width="4" fill="none" stroke-linecap="round"/>
          <circle id="shooter" cx="150" cy="145" r="21" fill="url(#shot-ink)" stroke="#fff3cc" stroke-width="2"/>
        </svg><strong class="move-value"></strong>`;
    case 'TERRITORY':
      return `<h1>별을 놓을 곳을 터치하세요</h1>
        <div class="sky-pad" role="button" aria-label="별을 놓을 위치 선택">
        <span hidden>✦</span></div><strong class="move-value"></strong>`;
    case 'UNIQUE':
      return `<h1>가장 작은 단독 숫자는?</h1>
        <div class="number-picks">${Array.from({length:50},(_,i)=>
          `<button type="button" data-number="${i+1}">${i+1}</button>`).join('')}</div>`;
    case 'GREED':
      return `<div class="meter-title">현재 금고</div><strong class="move-value">0점</strong>
        <button type="button" class="medallion" id="cash-out">획득하기</button>
        <b class="bank"></b>`;
    case 'STOPWATCH':
      return `<div class="meter-title">목표 7.77초</div><strong class="move-value">0.00</strong>
        <button type="button" class="medallion" id="hold-time">꾹 누르기</button>`;
  }
}

function personal(game) {
  const {kind, challenge:{move}, value} = game;
  if (kind === 'GREED') return ['금고 폭발', `이번 라운드 ${move?.value ?? 0}점 · 누적 ${value ?? 0}점`];
  if (!move) return ['미참여', '이번 판에 제출한 기록이 없어요.'];
  if (kind === 'STOPWATCH') return [(move.value/1000).toFixed(3)+'초', '목표와의 차이 '+(value/1000).toFixed(3)+'초'];
  if (kind === 'UNIQUE') return [move.value+'번', value == null ? '같은 숫자가 있어요.' : '혼자 선택한 숫자예요!'];
  if (kind === 'TERRITORY') return ['내 별의 영토', (value/10000).toFixed(2)+'%'];
  return ['구슬 출발!', '빔에서 구슬의 움직임을 확인하세요.'];
}

// Created once per phase. Polls never replace the element holding an active pointer.
export function mountChallengePhone(content, game, send) {
  const {kind,phase,round} = game;
  const name = testInfo({testGame:kind}).name;
  const open = phase === 'OPEN';
  const [title,tip] = phase === 'READY' ? instructions[kind] : open ? [] : personal(game);
  const caption = kind === 'GREED' ? ' · '+round+'/3R' : round > 1 ? ' · 재도전' : '';
  content.innerHTML = `<section class="phone-card mobile-game challenge-pad">
    <header><b>${name}${caption}</b><strong class="mobile-clock"></strong></header>
    ${open ? controls(kind) : `<div class="mini-emblem">✦</div><h1>${title}</h1><p>${tip}</p>`}
    <p class="mobile-tip" role="status"></p></section>`;
  const card = content.querySelector('.challenge-pad');
  const get = selector => card.querySelector(selector);
  const note = get('.mobile-tip'), clock = get('.mobile-clock'), value = get('.move-value');
  const watch = get('#hold-time'), cash = get('#cash-out');
  let held, pointer, aim, request, until = performance.now()+game.remainingMs;

  function tick() {
    const now = performance.now();
    const left = Math.max(0,until-now);
    const move = request ?? game.challenge.move;
    const busy = request != null;
    clock.textContent = phase === 'READY' ? Math.ceil(left/1000)+'초' :
      open && kind !== 'GREED' && held == null ? challengeClock(left) : '';
    if (!open) {
      note.textContent = game.challenge.retry ? '유효 인원이 부족해 다시 진행합니다.' :
        phase === 'DONE' ? '빔에서 결과를 확인하세요.' :
        phase === 'REVEAL' && kind === 'GREED' && round < 3 ? '잠시 후 다음 라운드가 시작됩니다.' : '';
      return;
    }
    let message = '마감 전까지 바꿀 수 있어요.';
    if (watch) {
      watch.disabled = !!move || !left;
      const elapsed = held == null ? 0 : now-held;
      value.textContent = move ? (move.value/1000).toFixed(3)+'초' :
        elapsed >= 2000 ? '?.??' : (elapsed/1000).toFixed(2);
      watch.textContent = move ? '측정 완료' : held == null ? '꾹 누르기' : '손을 떼세요';
      message = move ? '목표와의 차이 '+(Math.abs(move.value-7770)/1000).toFixed(3)+'초' :
        held == null ? '한 번만 도전합니다. 2초 후 시간이 가려져요.' : '7.77초라고 느껴지는 순간 손을 떼세요.';
    } else if (cash) {
      cash.disabled = !!move || !left;
      const s = Math.max(0,15-left/1000);
      value.textContent = busy ? '···' : (move?.value ?? Math.floor(20*s+5*s*s))+'점';
      cash.textContent = busy ? '전송 중' : move ? '획득 완료' : '획득하기';
      get('.bank').textContent = '누적 '+(game.value ?? 0)+'점';
      message = move ? '이번 판 점수를 챙겼어요. 금고가 터져도 유지돼요.' : '금고가 터지기 전에 한 번만 누르세요.';
    } else if (kind === 'UNIQUE') {
      for (const btn of content.querySelectorAll('[data-number]')) {
        btn.setAttribute('aria-pressed',String(+btn.dataset.number === move?.value));
        btn.disabled = !left;
      }
      if (move) message = move.value+'번 선택 완료 · 변경 가능';
    } else if (kind === 'TERRITORY') {
      const star = get('.sky-pad span'), pos = aim ?? move;
      star.hidden = !pos;
      if (pos) {
        star.style.left = pos.x/10+'%';
        star.style.top = pos.y/7+'%';
      }
      value.textContent = pos ? '별 위치 선택 완료' : '어느 곳이 가장 넓을까요?';
    } else {
      const {x,y} = aim ?? move ?? {x:0,y:0};
      const power = Math.min(100,Math.round(Math.hypot(x,y)));
      const X = 150-x, Y = 145+y;
      const orb = get('#shooter'), sling = get('#sling');
      orb.setAttribute('cx',X); orb.setAttribute('cy',Y);
      sling.setAttribute('x2',X); sling.setAttribute('y2',Y);
      get('#flight').setAttribute('d',power ? `M150 145 l${x} ${-y} m${-(x+y)*.14} ${(y-x)*.14} l${(x+y)*.14} ${(x-y)*.14} l${(y-x)*.14} ${(y+x)*.14}` : '');
      value.textContent = '힘 '+power+'%　·　'+(x ? (x>0?'오른쪽 ':'왼쪽 ')+Math.round(Math.abs(Math.atan2(x,y))*180/Math.PI)+'°':'정면');
      const hour = Math.round(6+12*game.challenge.seat/game.challenge.count)%12 || 12;
      message = '내 구슬은 빔의 '+hour+'시 방향 · '+(!move?'아래로 당기세요.':'다시 당기면 변경돼요.');
    }
    note.textContent = busy ? '전송 중…' : left ? message : '입력 마감';
  }

  function commit(move) {
    if (performance.now() >= until) return;
    request = move;
    tick();
    send(move);
  }

  if (open) {
    if (cash) cash.onclick = () => commit({value:1});
    const picks = get('.number-picks');
    if (picks) picks.onclick = e => {
      const n = e.target.closest('[data-number]');
      if (n) commit({value:+n.dataset.number});
    };
    const pad = watch ?? get('.sky-pad, .pull-pad');
    if (pad) {
      const drag = e => {
        const box = pad.getBoundingClientRect();
        const x = (e.clientX-box.left)/box.width, y = (e.clientY-box.top)/box.height;
        if (kind === 'TERRITORY') return {x:Math.round(1000*Math.max(0,Math.min(1,x))),y:Math.round(700*Math.max(0,Math.min(1,y)))};
        const dx = 150-x*300, dy = Math.max(0,y*288-145);
        const scale = Math.max(1,Math.hypot(dx,dy)/100);
        return {x:Math.round(dx/scale),y:Math.round(dy/scale)};
      };
      pad.oncontextmenu = e => e.preventDefault();
      pad.onpointerdown = e => {
        if (pointer != null || e.button !== 0 || performance.now() >= until) return;
        pad.setPointerCapture(e.pointerId);
        pointer = e.pointerId;
        if (watch) held = performance.now();
        else aim = drag(e);
        tick();
      };
      pad.onpointermove = e => {
        if (pointer !== e.pointerId || watch) return;
        aim = drag(e);
        tick();
      };
      pad.onpointerup = e => {
        if (pointer !== e.pointerId) return;
        const move = watch ? {value: Math.round(performance.now()-held)} : drag(e);
        pointer = held = aim = null;
        if (kind !== 'STRIKE' || move.y > 0) commit(move);
        else tick();
      };
      pad.onlostpointercapture = () => { if (pointer != null) { pointer = held = aim = null; tick(); } };
    }
  }

  return {
    interval: cash || watch ? 40 : 200,
    update(next,pending,end) {
      game = next;
      request = pending;
      until = end;
      tick();
    },
  };
}
