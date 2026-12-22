import { esc } from './poll.js';
import { handIcon, hands, rpsMode, rpsRule } from './rps.js';
import { serial } from './draw-shared.js';

// Only the server can reveal Stephen's hand or change the surviving roster.
export function mountRps(screen, rows, rules, chime, qualifier) {
  const roster = new Map(rows.map(p => [p.id,p.label]));
  let stage, previous;
  screen.innerHTML = `<section class="duel-stage">
    <aside class="duel-host">
      <div class="collapse-caption">BEAT STEPHEN</div><h1>스테파노를 이겨라</h1>
      <div class="duel-medal"></div>
      <h2></h2>
      <div class="duel-rules"><span>${rpsMode(rules)}</span><b>${rpsRule(rules)}</b></div>
    </aside>
    <section class="duel-board">
      <header><b></b><h2></h2></header>
      <div class="duel-grid"></div>
      <footer></footer>
    </section>
  </section>`;
  const get = selector => screen.querySelector(selector);
  const grid = get('.duel-grid'), medal = get('.duel-medal');
  const hero = get('.duel-host h2'), title = get('.duel-board h2'), footer = get('.duel-board footer');

  function update(board) {
    const { round, phase, players, host, replay, responded, remainingMs, entered } = board;
    const key = round + '/' + phase;
    const open = phase === 'OPEN', result = phase === 'REVEAL';
    const seconds = Math.ceil(remainingMs/1000);
    if (stage !== key) {
      if (stage && result) chime(replay ? 330 : 784);
      stage = key;
      get('.duel-stage').dataset.phase = phase;
      get('.duel-board header b').textContent = round ? 'ROUND ' + serial(round) : 'STANDBY';
      hero.textContent = result ? '스테파노의 손 · ' + hands[host] : open ? '참가자 선택 중' :
        phase === 'HOST' ? '스테파노 선택 중' : '대결 준비';
      medal.innerHTML = result ? handIcon(host) : open ? '<strong></strong><small>남은 시간</small>' :
        `<div class="duel-symbols">${Object.keys(hands).map(handIcon).join('')}</div>`;
      title.textContent = result ? (replay ? (qualifier?'세 명 미만 · 재대결':'전원 탈락 · 재대결') : '생존자 ' + players.length + '명') :
        '참가자 ' + players.length + '명';
      footer.textContent = result ? (replay ? '이번 라운드에 참여한 ' + entered + '명이 다시 도전합니다.' :
        entered + '명 중 ' + (entered-players.length) + '명 탈락　·　' + players.length + '명 생존') :
        qualifier ? '승리와 무승부가 생존합니다. 두 판 뒤 황금 왕관 쟁탈전으로 넘어갑니다.' : '휴대폰으로 참가해 주세요. 게임 종료 시 생존자 전원이 당첨됩니다.';
      if (board.reserved) {
        title.textContent = '생존자 ' + board.reserved.length + '명 · 희망자 모집';
        footer.textContent = '직전 참가자 중 장기자랑을 희망하는 분은 손을 들어 주세요. 빈자리 ' +
          (3-board.reserved.length) + '명을 추첨합니다.';
      }
      const cols = Math.max(1,Math.round(Math.sqrt(players.length*1.4)));
      grid.style.setProperty('--cols',Math.min(cols,players.length));
      grid.style.setProperty('--rows',Math.ceil(players.length/cols));
      grid.innerHTML = players.map(id =>
        `<div data-seat="${id}"><span>${esc(roster.get(id))}</span></div>`).join('');
      for (const el of grid.children) {
        const label = el.firstElementChild;
        label.style.transform = 'scaleX(' + Math.min(1,(el.clientWidth-8)/label.offsetWidth) + ')';
      }
    }
    if (open) {
      if (seconds !== previous && seconds > 0 && seconds <= 3) chime(520);
      previous = seconds;
      medal.querySelector('strong').textContent = serial(seconds);
      medal.style.setProperty('--left', remainingMs / 15000);
      medal.classList.toggle('urgent', seconds <= 3);
      title.textContent = '선택 완료 ' + responded.length + ' / ' + entered + '명';
      footer.textContent = '휴대폰에서 가위, 바위, 보 중 하나를 고르세요. 미응답자는 탈락합니다.';
      const done = new Set(responded);
      for (const el of grid.children) el.classList.toggle('answered',done.has(Number(el.dataset.seat)));
    } else {
      medal.classList.remove('urgent');
      medal.style.removeProperty('--left');
    }
  }

  update({phase:'PREVIEW', round: 0, players:rows.map(p => p.id)});
  return { update };
}
