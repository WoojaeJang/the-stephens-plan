import { $, api, clockText, currentDraw, poll, notice, teams } from './poll.js';
import { progressStrip, navigationPanel, restartWarning, resetWarning, endGameWarning, isResult } from './admin-navigation.js';
import { panels } from './admin-panels.js';
import { installScoreboard, scoreStrip } from './admin-scores.js';
import { deskView, showMode } from './admin-desk.js';
import { updateDrawControls, drawCommand } from './admin-draw.js';
const labels = {
  winners: '추첨 기록',
  live: '진행 콘솔',
  roster: '참가자 명단',
  history: '라운드 기록',
  scores: '점수·순위',
  settings: '입장 설정',
  mc: '사회자 대본',
  navigation: '전체 순서 · 이동 · 초기화',
};
let state,
  rendered = -1,
  minRevision = -1,
  tab = 'live',
  writing = false,
  edited = false,
  connected = false,
  attempted = false;
const ui = { person: null, round: { 1: null, 3: null }, target: null };
const list = (selector) => Array.from(document.querySelectorAll(selector));
const number = (input) => (input.value === '' ? null : Number(input.value));
const dialog = $('#operator-dialog');
const htmlCache = new Map();
let pendingExclusions;
const syncScores = installScoreboard(() => state, send);
function put(id, html) {
  // Keep the live checkboxes intact until the last rapid edit has been saved.
  if (id === '#live-roster' && pendingExclusions) return;
  if (htmlCache.get(id) === html) return;
  const node = $(id);
  const focused = node.contains(document.activeElement) ? document.activeElement : null;
  const token = focused?.dataset.cmd
    ? [focused.dataset.cmd, focused.dataset.id, focused.dataset.action]
    : null;
  const scroll = Array.from(node.querySelectorAll('.team-scroll')).map((el) => el.scrollTop);
  const opened = node.querySelector('.unassigned')?.open;
  node.innerHTML = html;
  htmlCache.set(id, html);
  if (opened && node.querySelector('.unassigned')) node.querySelector('.unassigned').open = true;
  node.querySelectorAll('.team-scroll').forEach((el, i) => {
    el.scrollTop = scroll[i] ?? 0;
  });
  if (token)
    Array.from(node.querySelectorAll('[data-cmd]'))
      .find(
        (el) =>
          el.dataset.cmd === token[0] &&
          el.dataset.id === token[1] &&
          el.dataset.action === token[2] &&
          !el.disabled,
      )
      ?.focus({ preventScroll: true });
}
function showLogin() {
  connected = false;
  state = null;
  rendered = -1;
  minRevision = -1;
  edited = false;
  tab = 'live';
  if (dialog.open) dialog.close();
  syncScores();
  htmlCache.clear();
  $('#login').hidden = false;
  $('#console').hidden = true;
}
function renderLive() {
  const view = deskView(state);
  const mode = showMode(state);
  const badge = $('#show-mode');
  if (badge.dataset.mode !== mode.id) {
    badge.dataset.mode = mode.id;
    badge.textContent = mode.label;
    badge.title = state.directory;
    document.title = mode.label + " · THE STEPHEN'S PLAN / ADMIN";
  }
  $('#sample-quiz').hidden = mode.id === 'rehearsal' || !state.sampleQuiz;
  put('#progress-strip', progressStrip(state));
  put('#metrics', view.metrics);
  put('#scene-banner', view.banner);
  put('#team-scores', scoreStrip(state));
  const detailedRound =
    state.progress.activeBonusId == null &&
    (state.scene.startsWith('RESULT_') || state.scene === 'FINAL' ||
      (['PLATFORM', 'SILENT_ORDER'].includes(state.scene) && state.activeRoundNo != null));
  $('#desk').classList.toggle('game-desk', detailedRound);
  $('#desk').classList.toggle(
    'draw-desk',
    state.progress.activeBonusId != null ||
      (state.scene.startsWith('DRAW_') && state.progress.reviewing == null),
  );
  put(
    '#live-roster',
    detailedRound && view.board
      ? '<details class="round-roster"><summary>조별 참가자 현황</summary>' + view.board + '</details>'
      : view.board,
  );
  put('#stage-summary', view.summary);
  put('#transport', view.transport);
}
function render() {
  if (!state) return;
  if (tab === 'live') {
    $('#panel').innerHTML =
      state.progress.activeBonusId != null || state.progress.reviewing == null ? panels(state, tab, ui) : '';
  } else {
    $('#panel').replaceChildren();
    $('#dialog-title').textContent =
      tab === 'roster' && ui.person != null ? (ui.person === 0 ? '참가자 추가' : '참가자 상세') : labels[tab];
    $('#dialog-body').innerHTML =
      tab === 'navigation' ? navigationPanel(state, ui.target) : panels(state, tab, ui);
  }
  updateDrawControls(state, writing || !connected);
  rendered = state.revision;
  edited = false;
  $('#connection').textContent = '';
}
function receive(next, force = false) {
  if (next.revision < minRevision || (state && next.revision < state.revision)) return;
  const prev = state;
  state = next;
  connected = true;
  $('#login').hidden = true;
  $('#console').hidden = false;
  if (prev && (prev.scene !== next.scene || prev.activeRoundNo !== next.activeRoundNo))
    ui.round = { 1: null, 3: null };
  if (prev && prev.scene !== next.scene) $('#desk').scrollTop = 0;
  renderLive();
  if (prev?.revision !== next.revision || prev?.phase !== next.phase) syncScores();
  if (rendered !== next.revision || force || prev?.phase !== next.phase || prev?.rps?.phase !== next.rps?.phase) {
    if (edited && !force && rendered >= 0) {
      $('#connection').innerHTML =
        '진행 상태가 바뀌었습니다. <button type="button" data-cmd="refresh">새 상태 불러오기</button>';
      if (dialog.open) notice('진행 상태가 바뀌었습니다. 저장할 때 최신 상태를 확인해 주세요.');
    } else render();
  } else {
    list('[data-clock]').forEach(el => { el.textContent = clockText(Number(el.dataset.clock)); });
    list('[data-online]').forEach((cell) => {
      const x = next.participants.find((row) => row.person.id === Number(cell.dataset.online));
      cell.textContent = x?.online ? '접속' : '—';
    });
    if (!edited) $('#connection').textContent = '';
    updateDrawControls(state, writing || !connected);
  }
}
const refresh = poll(
  async () => {
    if (writing || (attempted && !connected)) return;
    const s = await api('/api/admin/state');
    attempted = true;
    if (!writing) receive(s);
  },
  500,
  (e) => {
    if (e.status === 401) {
      attempted = true;
      showLogin();
    } else {
      if (state) updateDrawControls(state, true);
      $('#connection').textContent = '연결을 다시 확인하고 있습니다.';
    }
  },
);
async function send(method, path, body) {
  if (writing) return false;
  const award = path.startsWith('/extra-points');
  if (rendered !== state?.revision) {
    if (award) {
      $('#points-error').textContent = '진행 상태가 바뀌었습니다. 창을 닫고 새 상태를 불러와 주세요.';
      return false;
    }
    receive(await api('/api/admin/state'), true);
    notice('진행 상태가 바뀌어 다시 불러왔습니다. 값을 확인해 주세요.');
    return false;
  }
  writing = true;
  updateDrawControls(state, true);
  $('#panel').inert = true;
  $('#panel').setAttribute('aria-busy', 'true');
  try {
    const response = await api('/api/admin' + path, method, body, rendered);
    minRevision = response.revision;
    const next = await api('/api/admin/state');
    // Keep unsubmitted lineup, count and penalty inputs while paying a separate award.
    if (award && edited && response.revision === next.revision) {
      rendered = next.revision;
      receive(next);
    } else {
      edited = false;
      receive(next, true);
    }
    return true;
  } catch (e) {
    if (e.status === 401) showLogin();
    if (e.code === 'STALE_REVISION') {
      edited = false;
      receive(await api('/api/admin/state'), true);
    }
    const error = $('#navigation-error');
    if (award && $('#points-dialog').open) $('#points-error').textContent = e.message;
    else if (error) error.textContent = e.message;
    else notice(e.message);
    return false;
  } finally {
    writing = false;
    if (state) updateDrawControls(state, !connected);
    $('#panel').inert = false;
    $('#panel').removeAttribute('aria-busy');
    refresh();
  }
}
function updateLineup(editor, resize) {
  const size = number($('#lineup-size', editor));
  let valid = true;
  for (const card of editor.querySelectorAll('.team-card')) {
    const boxes = Array.from(card.querySelectorAll('input'));
    const selected = boxes.filter((box) => box.checked);
    if (resize) {
      for (const box of selected.slice(size)) box.checked = false;
      if (selected.length < size) {
        const available = boxes.filter((box) => !box.checked);
        for (const box of available.slice(0, size - selected.length)) box.checked = true;
      }
    }
    const count = card.querySelectorAll('input:checked').length;
    $('.lineup-count', card).textContent = count + ' / ' + size + '명';
    card.classList.toggle('incomplete', count !== size);
    if (count !== size) valid = false;
  }
  editor.classList.add('changed');
  $('[data-cmd="lineup"]', editor).disabled = !valid;
  $('.lineup-hint', editor).textContent = valid
    ? '조별 ' + size + '명씩 선택했습니다. 명단을 확인하고 저장해 주세요.'
    : '표시된 조의 출전자를 ' + size + '명으로 맞춰 주세요.';
}
document.addEventListener('input', (e) => {
  if (!e.target.closest('#panel,#dialog-body')) return;
  if (e.target.id === 'survivor-limit') return;
  if (e.target.matches('input,textarea,select') && !e.target.readOnly) edited = true;
  const editor = e.target.closest('#lineup');
  if (editor) updateLineup(editor, e.target.id === 'lineup-size');
  if (e.target.hasAttribute('data-attempt')) {
    e.target.dataset.source = 'MANUAL';
    e.target.closest('tr').querySelector('[data-source-label]').textContent = '직접 입력';
  }
});
document.addEventListener('change', async (e) => {
  if (e.target.id !== 'survivor-limit' || writing) return;
  const test = state.progress.collapseTest;
  if (!test) return;
  const ok = await send('PUT', '/draws/' + test.id + '/survivor-limit', { survivorLimit: Number(e.target.value) });
  if (!ok) e.target.value = test.survivorLimit;
});
document.addEventListener('submit', async (e) => {
  e.preventDefault();
  const f = e.target;
  if (f.id === 'login-form') {
    try {
      await api('/api/operator/session', 'POST', { key: f.elements.key.value });
      f.reset();
      connected = true;
      receive(await api('/api/admin/state'), true);
      refresh();
    } catch (err) {
      notice(err.status === 401 ? '운영 키를 확인해 주세요.' : err.message);
    }
  } else if (f.id === 'url-form') {
    if (await send('PUT', '/join-url', { url: f.url.value.trim() }))
      notice('입장 주소를 저장했습니다. 빔과 사회자 대본 QR을 확인하세요.');
  } else if (f.id === 'roster-form') {
    const data = Object.fromEntries(new FormData(f)),
      clearFields = [];
    for (const k of ['phone', 'birthDate', 'feastDay', 'teamNo', 'exchangeTeamNo']) {
      if (!data[k]) {
        delete data[k];
        clearFields.push(k);
      } else if (k.endsWith('No')) data[k] = Number(data[k]);
    }
    data.actingLeader = f.actingLeader.checked;
    data.staff = f.staff.checked;
    data.clearFields = clearFields;
    const id = Number(f.dataset.id);
    if (await send(id ? 'PATCH' : 'POST', '/participants' + (id ? '/' + id : ''), data)) {
      leavePerson();
      notice('명단을 저장했어요.');
    }
  }
});
let fromRoster = false;
function selectTab(next, target = state.scene) {
  $('#tools-menu').open = false;
  if (next === 'navigation') {
    if (edited && !confirm('저장하지 않은 입력이 있습니다. 입력을 취소하고 전체 순서를 열까요?')) return;
    ui.target = target;
  }
  if (next === 'roster') ui.person = null;
  tab = next;
  render();
  if (!dialog.open) dialog.showModal();
}
function leavePerson() {
  ui.person = null;
  if (fromRoster) selectTab('roster');
  else dialog.close();
}
dialog.addEventListener('close', () => {
  tab = 'live';
  ui.person = null;
  fromRoster = false;
  $('#dialog-body').replaceChildren();
  render();
});
async function command(b) {
  const d = b.dataset,
    cmd = d.cmd,
    id = Number(d.id),
    n = Number(d.n),
    team = Number(d.team);
  if (
    cmd.startsWith('bonus-') ||
    cmd === 'winner' ||
    cmd === 'new-draw' ||
    (cmd.startsWith('draw-') && cmd !== 'draw-exclude')
  )
    return drawCommand(b, state, send, edited);
  if (cmd === 'refresh') {
    receive(await api('/api/admin/state'), true);
    return;
  }
  if (cmd === 'settings') return selectTab('settings');
  if (cmd === 'open-step') return selectTab('navigation', d.step);
  if (cmd === 'pick-step') {
    ui.target = d.step;
    render();
    return;
  }
  if (['navigate', 'reset-step', 'reset-all', 'restart-step', 'restart-current', 'reset-round'].includes(cmd)) {
    const round = cmd === 'reset-round';
    const current = cmd === 'restart-current';
    const scene = round ? (d.game === '1' ? 'PLATFORM' : 'SILENT_ORDER') : current ? state.scene : ui.target;
    let path = '/navigation', body, message;
    if (cmd === 'reset-all') {
      $('#tools-menu').open = false;
      if (!confirm(
        '[' + showMode(state).label + '] 행사 전체를 초기화할까요?\n\n참가자 전원을 로그아웃하고 공통 제외 체크, 최초 접속 시각, 연습·투표, 모든 게임의 응답·점수·순위, 추가 점수 내역과 정규·추가 추첨 기록을 지웁니다.\n\n현재 DB의 명단, 행사 설정과 입장 QR은 유지됩니다. JSON을 다시 읽지 않습니다. 이 작업은 되돌릴 수 없습니다.'
      )) return;
      path = '/reset-all';
      body = { confirmed: true };
      message = '행사를 초기화했습니다. 참가자는 다시 입장해 주세요.';
    } else if (cmd === 'reset-step' || (current && scene.startsWith('VOTE_'))) {
      if (!confirm(resetWarning(scene))) return;
      path = '/reset-step';
      body = { scene };
      message = isResult(scene) ? '점수를 유지하고 발표 전으로 돌아왔습니다.' : '선택한 단계를 초기화했습니다.';
    } else {
      const target = round ? n : current
        ? scene === 'QUIZ' ? state.progress.quizNumber : null
        : $('#target-number') ? number($('#target-number')) : null;
      const restart = cmd !== 'navigate';
      if (restart && !confirm(restartWarning(scene, target))) return;
      body = { scene, number: target, restart };
      message = !restart ? '저장된 상태에서 이어갑니다.'
        : current || scene === 'QUIZ' ? '새 응답을 받고 있습니다.' : target + '라운드만 초기화했습니다.';
    }
    const previousRounds = ui.round;
    ui.round = { 1: null, 3: null };
    if (await send('POST', path, body)) {
      if (dialog.open) dialog.close();
      $('#desk').scrollTop = 0;
      notice(message);
    } else ui.round = previousRounds;
    return;
  }
  if (cmd === 'dismiss') {
    dialog.close();
    return;
  }
  if (cmd === 'review')
    return send('PUT', '/screen-review', { index: d.index === 'live' ? null : Number(d.index) });
  if (cmd === 'copy-join') {
    try {
      await navigator.clipboard.writeText(state.joinUrl);
      b.textContent = '복사 완료';
    } catch {
      const url = $('#url-form input');
      url.value = state.joinUrl;
      url.select();
      b.textContent = '선택한 주소를 복사하세요';
    }
    return;
  }
  if (cmd === 'qr') return state.joinUrl ? send('POST', '/display/qr-toggle') : selectTab('settings');
  if (cmd === 'appoint') {
    if (!await send('PUT', '/election/' + team, { participantId: id })) {
      htmlCache.delete('#live-roster');
      renderLive();
    }
    return;
  }
  if (cmd === 'exclude' || cmd === 'draw-exclude') {
    // Keep rapid clicks in order while each write obtains the next server revision.
    const pending = pendingExclusions ?? new Map();
    pending.set(id, b.checked);
    if (pendingExclusions) return;
    pendingExclusions = pending;
    const scene = state.scene, drawId = currentDraw(state)?.id;
    try {
      while (pending.size && state?.scene === scene && currentDraw(state)?.id === drawId) {
        if (drawId != null) {
          const selected = new Set(currentDraw(state).excluded);
          for (const [personId, checked] of pending) {
            if (checked) selected.add(personId);
            else selected.delete(personId);
          }
          pending.clear();
          if (!await send('PUT', '/draws/' + drawId + '/excluded', { participantIds: [...selected] })) break;
        } else {
          const [personId, excluded] = pending.entries().next().value;
          pending.delete(personId);
          if (!await send('PUT', '/participants/' + personId + '/excluded', { excluded })) break;
        }
      }
    } finally {
      pendingExclusions = null;
      htmlCache.delete('#live-roster');
      if (state) renderLive();
    }
    return;
  }
  if (cmd === 'reset-lineup') return render();
  if ($('#lineup.changed') && !['SKIP_ROUND', 'END_GAME'].includes(d.action) &&
      ['flow', 'use-chance', 'penalty', 'cancel-penalty'].includes(cmd)) {
    notice('출전자 변경 사항을 먼저 저장하거나 취소해 주세요.');
    return;
  }
  if (cmd === 'flow') {
    if (d.action === 'START_TIMER') {
      const round = state.platform.find(r => r.number === state.activeRoundNo);
      if (list('#platform-input tr[data-team]').some(tr =>
          number($('[data-attempt]', tr)) !== round.confirmed.teams[tr.dataset.team].attemptCount))
        return notice('변경한 도전 인원을 먼저 재확정해 주세요.');
    }
    if (
      ((state.scene === 'SILENT_ORDER' && ['SHOW_RULES', 'START_GAME'].includes(d.action)) ||
        (state.scene === 'CHOICE_4' && d.action === 'NEXT')) &&
      list('[data-chance-team]').some((x) => state.progress.chances[x.dataset.chanceTeam] !== x.value)
    ) {
      notice('조별 찬스 선택을 먼저 저장해 주세요.');
      return;
    }
    if (d.action === 'END_GAME') {
      const warning = endGameWarning(state);
      if (warning && !confirm(warning)) return;
    }
    if (state.activeRoundNo && d.action === 'SKIP_ROUND') {
      const order = state.scene === 'SILENT_ORDER';
      const rounds = order ? state.order : state.platform;
      const open = rounds.filter(r => !['SKIPPED', 'FINAL', 'RESULTS_SHOWN'].includes(r.status));
      const last = state.progress.gameEnds[order ? 3 : 1] ?? rounds.length;
      const count = rounds.filter(r => r.number <= last && ['FINAL', 'RESULTS_SHOWN'].includes(r.status)).length;
      const lost = order ? '미확정 채점과 감점은 지우고, 생략한 라운드의 찬스는 돌려줍니다.'
        : '생략한 라운드의 도전·성공 기록은 지우고 타이머를 종료합니다.';
      const detail = state.activeRoundNo + '라운드를 생략할까요?\n' +
        (open.length > 1 ? '다음 미확정 라운드로 이동합니다.' : '확정한 ' + count + '개 라운드만 집계하고 순위로 이동합니다.');
      if (open.length && !confirm(detail + '\n\n' + lost)) return;
    }
    return send('POST', '/flow', { action: d.action });
  }
  if (cmd === 'round') {
    ui.round[d.game] = n;
    render();
    return;
  }
  if (cmd === 'person' || cmd === 'close-person') {
    if (cmd === 'close-person') {
      leavePerson();
      return;
    }
    fromRoster = tab === 'roster' && ui.person == null;
    selectTab('roster');
    ui.person = id;
    render();
    $('#roster-form input[name=name]')?.focus();
    return;
  }
  if (cmd === 'archive' || cmd === 'reset') {
    if (
      confirm(
        cmd === 'archive' ? '이 참가자를 명단에서 삭제할까요? 일시적으로 빼려면 진행 화면의 제외 칸을 사용하세요.' : '이 참가자의 세션을 초기화할까요?',
      )
    ) {
      const ok = await send(
        cmd === 'archive' ? 'DELETE' : 'POST',
        '/participants/' + id + (cmd === 'reset' ? '/reset-session' : ''),
      );
      if (ok && cmd === 'archive' && ui.person != null) leavePerson();
    }
    return;
  }
  if (cmd === 'choices' && list('[data-chance-team]').some((x) => !x.value))
    return notice('네 조의 찬스를 모두 선택해 주세요.');
  if (cmd === 'choices')
    return send('PUT', '/order/chances', {
      choices: Object.fromEntries(list('[data-chance-team]').map((x) => [x.dataset.chanceTeam, x.value])),
    });
  if (cmd === 'platform') {
    const tbl = $('#platform-input'),
      rows = list('#platform-input tr[data-team]').map((tr) => {
        const a = $('[data-attempt]', tr);
        return {
          teamNo: Number(tr.dataset.team),
          attemptCount: number(a),
          attemptSource: a.dataset.source,
          successCount: number($('[data-success]', tr)),
        };
      });
    if (rows.some((t) => t.attemptCount === null)) {
      notice('네 조의 도전 인원을 입력해 주세요.');
      return;
    }
    return send('PUT', '/platform/rounds/' + tbl.dataset.n, { operation: d.op, teams: rows });
  }
  if (cmd === 'add-platform') return send('POST', '/platform/rounds', { unitPoints: number($('#add-unit')) });
  if (cmd === 'delete-platform' && confirm('마지막 미진행 라운드를 삭제할까요?'))
    return send('DELETE', '/platform/rounds/' + n);
  const round = '/order/rounds/' + n;
  if (cmd === 'lineup') {
    const draft = state.order.find((r) => r.number === n).draft;
    const editor = b.closest('#lineup');
    const body = {
      topic: $('#topic', editor)?.value ?? draft.topic,
      direction: $('#direction', editor)?.value ?? draft.direction,
      members: Object.fromEntries(
        teams.map((t) => [
          t,
          Array.from(editor.querySelectorAll('input[data-team="' + t + '"]:checked'), number),
        ]),
      ),
    };
    if (await send('PUT', round + '/lineup', body))
      notice(n + '라운드 출전자를 조별 ' + body.members[1].length + '명으로 저장했어요.');
    return;
  }
  if (cmd === 'use-chance') return send('PUT', round + '/chances/' + team, { used: d.used === 'true' });
  if (cmd === 'mark')
    return send('PUT', round + '/marks', { teamNo: team, participantId: id || null, all: !id, mark: d.mark });
  if (cmd === 'order-confirm') return send('POST', round + '/confirm');
  if (cmd === 'edit-penalty') {
    const p = state.order.find((r) => r.number === n).draft.penalties[d.id];
    $('#pen-team').value = p.teamNo;
    $('#pen-reason').value = p.reason;
    $('#pen-points').value = p.points;
    const save = $('[data-cmd="penalty"]');
    save.dataset.id = d.id;
    save.textContent = '감점 수정 저장';
    $('#pen-reason').focus();
    return;
  }
  if (cmd === 'penalty')
    return send('PUT', round + '/penalties/' + (d.id || crypto.randomUUID()), {
      teamNo: Number($('#pen-team').value),
      reason: $('#pen-reason').value,
      points: number($('#pen-points')),
    });
  if (cmd === 'cancel-penalty') return send('DELETE', round + '/penalties/' + d.id);
  if (cmd === 'ties')
    return send('PUT', '/results/' + d.scope + '/ties', {
      orderedGroups: Array.from(b.closest('details').querySelectorAll('[data-tie]'), (x) =>
        x.value
          .trim()
          .split(/[\s,]+/)
          .map(Number),
      ),
    });
  if (cmd === 'publish') return send('POST', '/results/' + d.scope + '/publish');
  if (cmd === 'key') return send('PUT', '/quiz/prompts/' + id + '/key', { correctId: $('#key-' + id).value });
  if (cmd === 'show-key') return send('POST', '/quiz/prompts/' + id + '/publish');
}
document.addEventListener('click', (e) => {
  const tabButton = e.target.closest('[data-tab]');
  if (tabButton && !writing) return selectTab(tabButton.dataset.tab);
  const b = e.target.closest('[data-cmd]');
  if (!b) return;
  const exclusionEdit = ['exclude', 'draw-exclude'].includes(b.dataset.cmd);
  if (writing && !(exclusionEdit && pendingExclusions)) {
    if (exclusionEdit) e.preventDefault();
    return;
  }
  command(b).catch((err) => notice(err.message));
});
