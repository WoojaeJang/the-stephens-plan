import { api } from './poll.js';
import { mountChallengePhone } from './play-challenge.js';
import { handButtons, handIcon, hands, rpsRule } from './rps.js';

function rpsBody(next) {
  const { phase, rps } = next;
  const rules = rpsRule(rps);
  if (phase === 'OPEN') return `<h1>어떤 손을 낼까요?</h1><b>${rules}</b>
    <div class="mobile-hands">${handButtons()}</div>
    <p class="mobile-tip" role="status"></p>`;
  if (phase === 'HOST') return `<h1>스테파노 선택 중</h1>
    <div class="mobile-hands waiting">${Object.keys(hands).map(handIcon).join('')}</div>
    <p>${rules} · 잠시만 기다려 주세요.</p>`;
  if (phase === 'FILL') return '<h1>무대 참가자 모집</h1><p>장기자랑을 희망하시면 손을 들어 주세요. 생존자는 그대로 진출합니다.</p>';
  const out = phase === 'OUT';
  const title = out ? '탈락했습니다' : rps.replay ? '다시 도전!' : '생존했습니다!';
  const result = out ? '남은 참가자를 응원해 주세요.' : rps.replay ?
    '같은 인원으로 다시 도전합니다.' : '다음 진행을 기다려 주세요.';
  const reveal = rps.host ? `<div class="mobile-duel">
    <div>나${rps.hand ? handIcon(rps.hand) : '<i>—</i>'}<b>${hands[rps.hand] ?? '미응답'}</b></div>
    <div>스테파노${handIcon(rps.host)}<b>${hands[rps.host]}</b></div></div>` : '';
  return `<h1>${title}</h1>${reveal}<p>${result}</p>`;
}

// The same poll sends a cumulative step count and receives the current phase.
// No per-tap fetch, and retrying a lost response cannot move a runner twice.
export function randomPhone(content, refresh) {
  let game, key, until, timer, door, hand, challenge, move, taps = 0;

  function clear() {
    clearInterval(timer);
    challenge = move = null;
    key = game = door = hand = null;
    taps = 0;
  }

  function update() {
    if (challenge) return challenge.update(game, move, until);
    const seconds = Math.max(0, Math.ceil((until - performance.now()) / 1000));
    const clock = content.querySelector('.mobile-clock');
    if (clock) clock.textContent = seconds + '초';
    if (game?.phase !== 'OPEN') return;
    if (game.kind === 'RPS') {
      const selected = hand ?? game.rps.hand;
      for (const button of content.querySelectorAll('[data-hand]')) {
        button.disabled = seconds === 0;
        button.setAttribute('aria-pressed', String(button.dataset.hand === selected));
      }
      content.querySelector('.mobile-tip').textContent = !seconds ? '선택 마감' : hand ?
        hands[hand] + ' 전송 중' : selected ? hands[selected] + ' 선택 완료 · 마감 전까지 바꿀 수 있어요.' :
        '미응답 시 탈락합니다.';
    } else if (game.kind === 'GATE') {
      const selected = door ?? game.value;
      for (const button of content.querySelectorAll('[data-door]')) {
        button.disabled = seconds === 0;
        button.setAttribute('aria-pressed', String(Number(button.dataset.door) === selected));
      }
      content.querySelector('.mobile-tip').textContent = !seconds ? '선택 마감' : door ?
        door + '번 문 선택 전송 중' : selected ? selected + '번 선택 완료 · 마감 전까지 바꿀 수 있어요.' :
        '시간이 끝나면 무작위로 배정돼요.';
    } else {
      const button = content.querySelector('#race-tap');
      button.disabled = !seconds || taps >= 100;
      const text = taps === 100 ? '도착!' : '뛰기';
      if (button.textContent !== text) button.textContent = text;
      content.querySelector('.race-distance').textContent = taps + ' m';
      content.querySelector('progress').value = taps;
    }
  }

  function render(next) {
    const id = [next.runId, next.round, next.phase].join('/');
    if (next.challenge) {
      if (key !== id) {
        clear();
        key = id;
        challenge = mountChallengePhone(content,next,choice => { move = choice; refresh(); });
        if (next.phase === 'READY' || next.phase === 'OPEN') timer = setInterval(update,challenge.interval);
      }
      game = next;
      until = performance.now() + next.remainingMs;
      return update();
    }
    const race = next.kind === 'RACE';
    if (key !== id) {
      clear();
      key = id;
      const duel = next.kind === 'RPS';
      const caption = duel ? '스테파노를 이겨라' + (next.round ? ' · ' + next.round + 'R' : '') :
        race ? '역전의 질주' : '운명의 문　·　' + next.round + '라운드';
      let body;
      if (duel) body = rpsBody(next);
      else if (next.phase === 'OPEN' && race) {
        body = `<h1 class="race-distance"></h1><progress max="100" aria-label="달린 거리"></progress>
          <button type="button" id="race-tap" disabled>뛰기</button>
          <p>한 번에 1m씩, 100m까지 달리세요.</p>`;
      } else if (next.phase === 'OPEN') {
        body = `<h1>문을 고르세요</h1><div class="mobile-doors">${Array.from({length: next.doors}, (_, i) =>
          `<button type="button" data-door="${i+1}" aria-pressed="false">${i+1}번</button>`).join('')}</div>
          <p class="mobile-tip" role="status"></p>`;
      } else if (next.phase === 'PLACED') {
        body = `<h1>${next.value}번 문</h1>
          <p>${next.auto ? '무작위로 배정됐어요.' : '선택이 확정됐어요.'} 문이 곧 열립니다.</p>`;
      } else if (next.phase === 'READY') {
        body = race ? '<h1>출발 준비</h1><p>뛰기를 연속으로 눌러 달리세요.</p>' :
          '<h1>문을 선택할 준비</h1><p>15초 안에 문을 고르세요.</p>';
      } else if (next.phase === 'DONE') {
        body = '<h1>결과 발표</h1><p>빔 화면에서 결과를 확인하세요.</p>';
      } else {
        const out = next.phase === 'OUT';
        const assigned = next.value ? next.value + '번 문 ' + (next.auto ? '자동 배정' : '선택') : '';
        body = `<h1>${out ? '탈락했습니다' : next.saved ? '구제됐어요!' : '통과했습니다!'}</h1>
          <p>${assigned}</p><p>${out ? '남은 참가자들을 응원해 주세요.' : '다음 발표를 기다려 주세요.'}</p>`;
      }
      content.innerHTML = `<section class="phone-card mobile-game">
        <header><b>${caption}</b>${['READY','OPEN'].includes(next.phase) ? '<strong class="mobile-clock"></strong>' : ''}</header>
        ${body}</section>`;
      if (['READY','OPEN'].includes(next.phase)) timer = setInterval(update, 200);
    }
    game = next;
    until = performance.now() + next.remainingMs;
    if (race) taps = Math.max(taps, next.value ?? 0);
    if (door === next.value) door = null;
    if (hand === next.rps?.hand) hand = null;
    update();
  }

  content.addEventListener('click', e => {
    if (game?.phase !== 'OPEN' || performance.now() >= until) return;
    const pick = e.target.closest('[data-door]');
    const action = e.target.closest('[data-hand]');
    if (action && game.kind === 'RPS') {
      hand = action.dataset.hand;
      update();
      refresh();
    } else if (pick && game.kind === 'GATE') {
      door = Number(pick.dataset.door);
      update();
      refresh();
    } else if (e.target.closest('#race-tap') && game.kind === 'RACE' && taps < 100) {
      taps++;
      update();
      if (taps === 100) refresh();
    }
  });

  async function state() {
    if (game?.phase === 'OPEN' && (move || door || hand || (game.kind === 'RACE' && taps > (game.value ?? 0)))) {
      const action = move ? {move} : hand ? {hand} : door ? {door} : {taps};
      try {
        const response = await api('/api/play/random', 'POST', {runId:game.runId, round:game.round, ...action});
        if (action.move === move) move = null;
        return response;
      } catch (err) {
        if (err.status === 400 && action.move === move) move = null;
        if (![403, 409].includes(err.status)) throw err;
        move = door = hand = null; // Round or game already changed while the phone was sending.
      }
    }
    return api('/api/play/state');
  }
  return { clear, render, state };
}
