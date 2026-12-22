import { testInfo } from './test-games.js';
import { $, currentDraw, notice } from './poll.js';
import { channelName, readyKey, isRunning, finished } from './draw-shared.js';
import { capacity } from '../luck/collapse.js';

const channel = new BroadcastChannel(channelName);
const displays = new Map();
let current,
  blocked = true;

channel.onmessage = ({ data }) => {
  if (!data?.displayId) return;
  if (data.type === 'leave') displays.delete(data.displayId);
  else displays.set(data.displayId, { ...data, time: Date.now() });
  if (current) updateDrawControls(current, blocked);
};

function matching(d) {
  for (const [id, item] of displays) if (Date.now() - item.time > 3000) displays.delete(id);
  return [...displays.values()].filter((m) => m.key === readyKey(d));
}

export function updateDrawControls(s, busy) {
  current = s;
  blocked = busy;
  const d = currentDraw(s);
  const running = isRunning(d);
  const bonus = s.progress.activeBonusId != null;
  const test = !!s.progress.collapseTest;
  const mini = !!d?.testGame;
  let hint = '';
  if (s.phase === 'OPEN') hint = '응답 마감 후 추첨 가능';
  else if (test) hint = running ? '테스트 중단 후 변경 가능' : '다른 게임으로 변경 가능';
  else if (running) hint = '추첨 결과 대기 중';
  else if (bonus) hint = '추가 경품 진행 중';
  $('#bonus-hint').textContent = hint;
  $('[data-cmd="bonus-open"]').disabled = busy || !!hint;
  for (const button of document.querySelectorAll('#tools-menu [data-test-game]'))
    button.disabled = busy || (test ? running || button.dataset.testGame === d.testGame : !!hint);
  $('[data-cmd="reset-all"]').disabled = busy || bonus || running;
  $('#progress-strip').inert = bonus || running;
  for (const el of document.querySelectorAll('.header-actions > [data-tab="roster"],[data-cmd="person"]'))
    el.disabled = bonus || running;
  for (const b of document.querySelectorAll('#tools-menu [data-tab]'))
    b.disabled = (bonus || running) && !['winners', 'settings'].includes(b.dataset.tab);
  const status = $('#draw-status');
  if (!status || !d || finished(d)) return;
  const signals = matching(d);
  const ready = signals.filter((m) => m.type === 'ready');
  const owner = signals.find((m) => m.displayId === d.displayId);
  const count = d.members.length - d.excluded.length;
  const start = $('[data-cmd="draw-start"]');
  if (start)
    start.disabled =
      busy ||
      running ||
      (mini ? count > capacity : d.courseIndex == null) ||
      !count ||
      ((count > 1 || d.testGame === 'RPS' || d.slot === 2 && d.series) && (ready.length !== 1 || signals.length !== 1));
  const retry = $('[data-cmd="draw-retry"]');
  if (retry) retry.hidden = owner?.type !== 'retry';
  const finishChallenge = $('[data-cmd="draw-challenge-finish"]');
  if (finishChallenge) {
    finishChallenge.disabled = busy || s.challenge?.phase !== 'OPEN';
    $('[data-cmd="draw-abort"]').disabled = busy || owner?.type === 'finishing' || owner?.type === 'saving';
  }
  const finishTail = $('[data-cmd="draw-tail-finish"]');
  if (finishTail) {
    finishTail.disabled = busy || owner?.type !== 'running' || owner.runId !== d.runId;
    $('[data-cmd="draw-abort"]').disabled = owner?.type === 'finishing' || owner?.type === 'saving';
  }
  let message;
  if (running)
    message =
      {
        running: mini ? (owner?.roundInfo || '게임 시작 중') : '구슬이 달리고 있어요',
        finishing: '당첨자 확정 중',
        saving: '결과 저장 중',
        retry: '저장 연결 확인 필요',
        error: '빔 실행 오류 · 중단 후 다시 준비하세요',
      }[owner?.type] ?? '담당 빔 연결 대기 · 창을 닫았다면 중단 후 다시 준비하세요';
  else if (!count) message = '추첨 대상자를 선택하세요';
  else if (mini && count > capacity) message = capacity + '명 이하로 선택하세요';
  else if (!mini && d.courseIndex == null) message = '코스를 선택하세요';
  else if (count === 1 && d.testGame !== 'RPS' && !(d.slot === 2 && d.series)) message = test ? '단독 ' + testInfo(d).result + ' 확인 필요' : '단독 당첨 확인 필요';
  else if (signals.length > 1) message = '빔 창을 하나만 남겨 주세요';
  else if (ready.length === 1) message = '빔 준비 완료 · ' + (mini ? count + '명' : '구슬 ' + count + '개');
  else if (signals[0]?.type === 'loading') message = '빔에서 코스 준비 중';
  else if (signals[0]?.type === 'error') message = d.slot === 5 && d.series
    ? '코스 준비 실패 · 빔 화면을 새로고침하세요' : '코스 준비 실패 · 코스를 다시 눌러 주세요';
  else message = '빔 연결 대기 · 같은 브라우저에서 빔 화면 열기';
  if (running && s.rps) {
    const game = s.rps;
    message = game.phase === 'OPEN'
      ? '선택 ' + game.responded.length + ' / ' + game.entered + '명　·　' + Math.ceil(game.remainingMs / 1000) + '초'
      : game.phase === 'HOST' ? '스테파노 차례' : game.reserved ? '무대 희망자 모집 중' :
        game.replay ? (d.series ? '세 명 미만 · 재대결' : '생존자 없음') : game.players.length + '명 생존';
  }
  status.textContent = message;
  status.classList.toggle('ready', !running && !start?.disabled);
}

export async function drawCommand(b, state, send, edited) {
  const cmd = b.dataset.cmd;
  if (cmd === 'bonus-open' || cmd === 'bonus-again' || b.dataset.testGame) {
    if (edited) return notice('입력 중인 내용을 먼저 저장하거나 취소해 주세요.');
    $('#tools-menu').open = false;
    const opened = await send('POST', b.dataset.testGame ? '/draws/test?game=' + b.dataset.testGame : '/draws/bonus');
    if (opened) $('#desk').scrollTop = 0;
    return opened;
  }
  if (cmd === 'new-draw') return send('POST', '/draws');
  const d = currentDraw(state);
  if (!d) return;
  const path = '/draws/' + d.id;
  const test = !!state.progress.collapseTest;
  if (cmd === 'draw-series') {
    const action = b.dataset.action;
    let participantIds;
    if (action === 'AWARD') {
      if (d.slot === 4) {
        const selected = Number($('#stage-winner')?.value);
        if (!selected) return notice('오프라인 결승 승자를 선택해 주세요.');
        participantIds = [selected];
        if (!confirm(state.drawLabels[selected] + ' 님을 최종 당첨자로 공개할까요?')) return;
      } else if (!confirm('장기자랑에 참여한 세 명의 수상을 모두 기록할까요?')) return;
    }
    if (action === 'FINALISTS') {
      const picks = [...document.querySelectorAll('[data-finalist]')];
      participantIds = picks.length ? picks.map(el => +el.value) :
        d.members.filter(m=>!d.excluded.includes(m.id)).map(m=>m.id);
      if (new Set(participantIds).size !== 3) return notice('세 명을 서로 다르게 선택하세요.');
      if (!confirm('선택한 세 명을 빔에 공개할까요?')) return;
    }
    if (action === 'SPECIAL_DRAW' && !confirm('공동 1위 중 한 명을 무작위로 뽑아 공개할까요?')) return;
    return send('POST', path + '/series', {action,participantIds});
  }
  if (cmd === 'draw-challenge-finish' && state.challenge?.phase === 'OPEN') {
    const { round, answered, singles } = state.challenge;
    const pending = d.members.length - d.excluded.length - answered.length;
    const details = d.testGame === 'UNIQUE'
      ? '현재 미선택 ' + pending + '명, 단독 선택 ' + singles.length + '명입니다. 작은 단독 숫자부터'
      : '현재 미제출 ' + pending + '명입니다. 마감 전 제출한 기록만으로';
    if (!confirm(d.series ? '미제출 ' + pending + '명은 0점으로 이 종목을 마감할까요?' : testInfo(d).name + ' 게임을 지금 종료할까요?\n' + details + ' 최대 ' + d.survivorLimit +
        '명을 뽑습니다. 유효한 기록이 없으면 당첨자 없이 종료됩니다.')) return;
    return send('POST', path + '/challenge/finish', {runId: d.runId, round});
  }
  if (cmd === 'draw-tail-finish' && d.testGame === 'TAIL' && isRunning(d)) {
    if (!confirm('지금 종료할까요? 확인을 누를 때 살아 있는 사람 중 꼬리가 많은 순으로 ' + d.survivorLimit + '명을 확정합니다.')) return;
    b.disabled = true;
    channel.postMessage({ type: 'finish-tail', runId: d.runId, target: d.displayId });
    return;
  }
  if (cmd === 'draw-rps-option') {
    const key = b.dataset.key, value = b.dataset.value === 'true';
    if (d.rpsRules[key] !== value)
      return send('PUT', path + '/rps', { ...d.rpsRules, [key]: value });
    return;
  }
  if (cmd === 'draw-rps-pick') {
    for (const el of document.querySelectorAll('#panel [data-hand]'))
      el.setAttribute('aria-pressed', String(el === b));
    $('[data-cmd="draw-rps-open"]').disabled = false;
    return;
  }
  if (cmd.startsWith('draw-rps-') && state.rps) {
    const { round, players, entered, responded } = state.rps;
    const action = cmd.slice('draw-rps-'.length).toUpperCase();
    const hand = action === 'OPEN' ? $('#panel [data-hand][aria-pressed="true"]')?.dataset.hand : undefined;
    if (action === 'OPEN' && !d.rpsRules.randomHost && !hand) return notice('손을 먼저 선택해 주세요.');
    if (action === 'CLOSE' && responded.length < entered &&
        !confirm('아직 ' + (entered-responded.length) + '명이 응답하지 않았습니다. 지금 마감할까요?')) return;
    if (action === 'FINISH' && state.rps.reserved) {
      const volunteers = [...document.querySelectorAll('[data-volunteer]:checked')].map(el => +el.value);
      const needed = 3 - state.rps.reserved.length;
      if (volunteers.length < needed) return notice('희망자를 ' + needed + '명 이상 선택해 주세요.');
      if (!confirm('생존자를 유지하고 희망자 ' + volunteers.length + '명 중 ' + needed + '명을 뽑아 공개할까요?')) return;
      return send('POST', path + '/rps', { runId:d.runId, round, action, volunteers });
    }
    if (action === 'FINISH' && !confirm(d.series ? players.length + '명의 예선 통과를 확정할까요?' : '게임을 종료하고 생존자 ' + players.length + '명 전원을 당첨자로 확정할까요?')) return;
    return send('POST', path + '/rps', { runId:d.runId, round, action, hand });
  }
  if (cmd === 'bonus-retest' && test) return send('PUT', path + '/winner', { participantId: null });
  if (cmd === 'bonus-return') return send('POST', path + '/return');
  if (cmd === 'draw-course') {
    const courseIndex = Number(b.dataset.course);
    if (d.courseIndex === courseIndex && matching(d).some(m => m.type === 'error'))
      return channel.postMessage({ type: 'prepare', key: readyKey(d) });
    return send('PUT', path + '/course', { courseIndex });
  }
  if (cmd === 'draw-start') {
    const rows = d.members.filter((m) => !d.excluded.includes(m.id));
    if (!rows.length || (d.testGame ? rows.length > capacity : d.courseIndex == null)) return;
    if (rows.length === 1 && d.testGame !== 'RPS' && !(d.slot === 2 && d.series)) {
      if (confirm(state.drawLabels[rows[0].id] + (test ? ' 님의 단독 ' + testInfo(d).result + ' 결과를 확인할까요?' : ' 님을 단독 당첨자로 확정할까요?')))
        return send('PUT', path + '/winner', { participantId: rows[0].id });
      return;
    }
    const signals = matching(d);
    if (signals.length !== 1 || signals[0].type !== 'ready') return notice('빔 연결을 확인하세요.');
    return send('POST', path + '/start', { setupVersion: d.setupVersion, displayId: signals[0].displayId });
  }
  if (cmd === 'draw-retry') return channel.postMessage({ type: 'resend', runId: d.runId });
  if (cmd === 'draw-abort' && confirm(test ? '테스트를 중단하고 같은 명단으로 다시 준비할까요?' :
    d.series ? '현재 종목을 중단하고 다시 준비할까요? 완료한 종목과 예선 결과는 유지됩니다.' : '추첨을 중단할까요? 같은 명단과 코스로 다시 준비합니다.'))
    return send('POST', path + '/abort', { runId: d.runId });
  if (cmd === 'winner') {
    const value = $('#winner').value;
    if (!value && !d.winner) return notice('당첨자를 선택하세요.');
    if (!value && !confirm('현재 당첨을 지우고 다시 준비할까요?')) return;
    if (value && Number(value) !== d.winner && !confirm('선택한 사람을 당첨자로 저장하고 빔에 공개할까요?'))
      return;
    return send('PUT', path + '/winner', { participantId: value ? Number(value) : null });
  }
}
