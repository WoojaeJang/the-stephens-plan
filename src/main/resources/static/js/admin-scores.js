import { $, esc, teams, notice } from './poll.js';

const games = [1, 2, 3];
const fmt = n => n.toLocaleString('ko-KR');
const plus = n => (n ? '+' : '') + fmt(n);
const sum = values => values.reduce((a, b) => a + b, 0);
const names = ids => ids.map(t => t + '조').join(' · ');
const published = (s, g, t) => s.progress.published[g]?.find(row => row.teamNo === t);
const totals = s => Object.fromEntries(teams.map(t =>
  [t, s.scoreboard.extras[t] + sum(games.map(g => published(s, g, t)?.points ?? 0))]));

function place(s, values, team) {
  if (Object.values(values).every(n => n === 0)) return '집계 전';
  const tied = teams.filter(t => values[t] === values[team]);
  const ahead = teams.filter(t => values[t] > values[team]).length;
  if (tied.length === 1) return (ahead + 1) + '위';
  if (games.some(g => !s.progress.published[g])) return '공동 ' + (ahead + 1) + '위';
  const rank3 = t => published(s, 3, t).rank;
  return (ahead + 1 + tied.filter(t => rank3(t) < rank3(team)).length) + '위';
}

function part(s, game, t) {
  const row = published(s, game, t);
  if (row) return fmt(row.points);
  const active = ['PLATFORM', 'QUIZ', 'SILENT_ORDER'][game - 1] === s.scene;
  if (s.scene === 'RESULT_' + game) return '<span class="waiting">발표 전</span>';
  if (active && s.phase !== 'SETUP' && s.phase !== 'RULES') return '<span class="waiting">진행 중</span>';
  return '<span class="muted">–</span>';
}

function roundsFor(s) {
  if (s.progress.activeBonusId != null || s.activeRoundNo == null) return [];
  if (s.scene === 'PLATFORM') return s.platform;
  if (s.scene === 'SILENT_ORDER') return s.order;
  return [];
}

function roundLine(s, rounds, team) {
  if (!rounds.length) return '';
  const points = n => s.scoreboard.rounds[n]?.[team];
  const total = sum(rounds.map(r => points(r.number) ?? 0));
  const cells = rounds.map(({number, status}) => {
    const value = status === 'SKIPPED' ? '생략' :
      number > s.progress.gameEnds[rounds[0].game] ? '제외' : points(number) ?? '–';
    return `<span class="${s.activeRoundNo === number ? 'current' : ''}"><small>${number}R</small><b>${value}</b></span>`;
  });
  return `<span class="round-values${rounds.length > 6 ? ' long' : ''}" style="--num-rounds:${rounds.length}">${cells.join('')}<span><small>원점수 합</small><b>${total}</b></span></span>`;
}

export function scoreStrip(s) {
  const rounds = roundsFor(s);
  $('#fold-scores').hidden = !rounds.length;
  const values = totals(s);
  return teams.map(t => {
    const rank = place(s, values, t);
    const parts = games.map(g => {
      const dirty = s.progress.dirty.includes(String(g));
      return `<span><small>게임 ${g}${dirty ? ' · 정정 중' : ''}</small><b>${part(s, g, t)}</b></span>`;
    }).join('');
    return `<button type="button" class="team-score${rank === '1위' ? ' first' : ''}${values[t]>9999?' wide':''}"
        data-award-team="${t}" title="${t}조에 추가 점수 지급">
      <span class="score-head"><strong>${t}조</strong><span class="score-place">${rank}</span>
        <span class="score-total">종합 <b>${fmt(values[t])}점</b></span><span class="add-icon" aria-hidden="true">＋</span>
      </span>
      <span class="score-parts">${parts}<span><small>추가 점수</small><b>${plus(s.scoreboard.extras[t])}</b></span></span>
      ${roundLine(s, rounds, t)}
    </button>`;
  }).join('');
}

function gapHint(s, after) {
  const remaining = games.filter(g => !s.progress.published[g]);
  if (!remaining.length) return { text: '종합 동점은 게임 3 순위로 판정합니다. 시상 후 변경한 점수는 최종 순위를 다시 공개해 주세요.' };
  const [a, b] = Object.values(after).sort((x, y) => y - x);
  const swing = sum(remaining.map(g => {
    const row = s.config.rankPointsByGame[g];
    return row[0] - row[3];
  }));
  const gap = a - b;
  const warning = gap > swing;
  const text = '지급 후 선두와 2위 차이 ' + fmt(gap) + '점　·　' +
    (warning ? '남은 게임의 최대 점수 차는 ' + fmt(swing) + '점입니다. 추가 지급 없이는 역전할 수 없습니다.'
      : '남은 게임에서 최대 ' + fmt(swing) + '점 차이를 좁힐 수 있습니다.');
  return { text, warning };
}

export function installScoreboard(getState, send) {
  const dialog = $('#points-dialog');
  const form = $('#points-form');
  const amount = $('#points-amount');
  const reason = $('#points-reason');
  const announce = $('#points-announce');
  const submit = $('#points-submit');
  const error = $('#points-error');
  const table = $('#points-summary tbody');
  const logs = $('#points-logs');
  let selected = new Set(), editing = null, saving = false;

  function preview() {
    const s = getState();
    const before = totals(s);
    const n = /^\d+$/.test(amount.value.trim()) ? Number(amount.value) : 0;
    const valid = Number.isSafeInteger(n) && n > 0 && selected.size > 0;
    const maxBase = sum(games.map(g => s.config.rankPointsByGame[g][0]));
    const after = { ...before };
    let safe = n <= Number.MAX_SAFE_INTEGER;
    if (valid) for (const t of teams) {
      const delta = (selected.has(t) ? n : 0) - (editing?.teams.includes(t) ? editing.points : 0);
      after[t] += delta;
      if (!Number.isSafeInteger(s.scoreboard.extras[t] + delta + maxBase)) safe = false;
    }
    const ready = valid && safe;
    table.innerHTML = teams.map(t => {
      const chosen = selected.has(t);
      const current = place(s, before, t);
      const next = place(s, after, t);
      return `<tr data-team="${t}" class="${chosen ? 'chosen' : ''}">
        <th><label><input type="checkbox" value="${t}" ${chosen ? 'checked' : ''}>${t}조</label></th>
        ${games.map(g => '<td>' + part(s, g, t) + '</td>').join('')}
        <td>${plus(s.scoreboard.extras[t])}</td><td>${fmt(before[t])}점</td>
        <td>${ready ? fmt(after[t]) + '점' : '–'}</td>
        <td class="${current !== next && ready ? 'changed' : ''}">${ready ? current + ' → ' + next : current}</td>
      </tr>`;
    }).join('');
    const ids = [...selected].sort();
    const team = ids[0];
    let label = '지급할 조와 점수를 선택하면 변경될 총점과 순위가 표시됩니다.';
    if (selected.size) label = names(ids) + '에 줄 점수를 직접 입력하세요.';
    if (ready) label = names(ids) + '　' + (ids.length === 1
      ? fmt(before[team]) + '점 → ' + fmt(after[team]) + '점' : '각 ' + fmt(n) + '점');
    else if (!safe) label = '합산할 수 있는 점수 범위를 넘었습니다.';
    else if (amount.value && !n) label = '점수는 1 이상의 정수로 입력해 주세요.';
    const hint = ready ? gapHint(s, after) : { text: '게임별 순위와 라운드 원점수는 유지됩니다.' };
    $('#points-preview').innerHTML = `<b>${label}</b><p>${hint.text}</p>`;
    $('#points-preview').classList.toggle('gap-warning', !!hint.warning);
    announce.disabled = !s.scoreboard.canAnnounce || !!editing;
    if (announce.disabled) announce.checked = false;
    $('#points-hint').textContent = editing ? '기존 지급 건을 수정합니다.' :
      announce.disabled ? '현재 빔 공개 없이 지급할 수 있습니다.' : '사유는 관리자만 볼 수 있습니다.';
    submit.textContent = editing ? '수정 저장' : ready ?
      (ids.length === 1 ? team + '조에 ' : ids.length + '개 조에 각 ') + fmt(n) + '점 지급' : '점수 지급';
    submit.disabled = !ready || saving;
  }

  function history() {
    const records = getState().progress.extraPoints;
    $('#points-history').innerHTML = records.slice().reverse().map(item => {
      const time = new Date(item.createdAt).toLocaleTimeString('ko-KR', { hour: '2-digit', minute: '2-digit' });
      return `<div class="points-log"><small>${time}</small><b>${names(item.teams)}　+${fmt(item.points)}점</b>
        <span>${esc(item.reason)}</span>
        <button type="button" data-edit="${item.id}">수정</button>
        <button type="button" data-remove="${item.id}">지급 취소</button></div>`;
    }).join('') || '<p>지급 내역이 없습니다.</p>';
  }

  function open(team, showLogs = false, item = null) {
    if (!getState() || saving) return;
    $('#tools-menu').open = false;
    form.reset();
    error.textContent = '';
    editing = item;
    selected = new Set(item?.teams ?? (team ? [team] : []));
    $('#points-title').textContent = item ? '추가 점수 수정' : '추가 점수 지급';
    if (item) {
      amount.value = item.points;
      reason.value = item.reason;
    } else if (team && getState().scene === 'ATTENDANCE' && getState().attendance?.first.includes(team)) {
      reason.value = '전원 입장 1위';
    }
    logs.open = showLogs;
    preview();
    history();
    if (!dialog.open) dialog.showModal();
    if (team || item) amount.select();
    if (showLogs) logs.scrollIntoView({block:'nearest'});
  }

  async function save(method, id, body, message) {
    if (saving) return;
    saving = true;
    error.textContent = '';
    form.inert = true;
    try {
      if (await send(method, '/extra-points' + (id ? '/' + id : ''), body)) {
        if (method === 'DELETE') {
          editing = null;
          form.reset();
          selected.clear();
          $('#points-title').textContent = '추가 점수 지급';
          logs.open = true;
          history();
        } else {
          dialog.close();
          notice(message);
        }
      }
    } finally {
      form.inert = false;
      saving = false;
      if (dialog.open) preview();
    }
  }

  $('#fold-scores').onclick = e => {
    const folded = $('#team-scores').classList.toggle('folded');
    e.currentTarget.setAttribute('aria-expanded', String(!folded));
    e.currentTarget.textContent = folded ? '라운드 펼치기 ▾' : '라운드 접기 ▴';
  };
  $('#points-open').onclick = () => open();
  $('#points-history-open').onclick = () => open(null, true);
  $('#team-scores').onclick = e => {
    const card = e.target.closest('[data-award-team]');
    if (card) open(Number(card.dataset.awardTeam));
  };
  $('#points-close').onclick = () => dialog.close();
  table.onclick = e => {
    const row = e.target.closest('[data-team]');
    if (!row) return;
    e.preventDefault();
    const team = Number(row.dataset.team);
    if (!selected.delete(team)) selected.add(team);
    preview();
    amount.focus();
  };
  amount.oninput = preview;
  form.onsubmit = e => {
    e.preventDefault();
    if (submit.disabled || saving) return;
    const ids = [...selected].sort();
    const points = Number(amount.value);
    save(editing ? 'PUT' : 'POST', editing?.id,
      {teams: ids, points, reason: reason.value.trim(), announce: announce.checked},
      names(ids) + '　+' + fmt(points) + (editing ? '점 수정 완료' : '점 지급 완료'));
  };
  $('#points-history').onclick = e => {
    const button = e.target.closest('button');
    if (!button) return;
    const {edit, remove} = button.dataset;
    const item = getState().progress.extraPoints.find(a => a.id === (edit || remove));
    if (!item) return;
    if (edit) open(null, false, item);
    else if (confirm(names(item.teams) + '에 지급한 ' + fmt(item.points) + '점을 취소할까요?'))
      save('DELETE', item.id);
  };
  return () => {
    if (!dialog.open) return;
    if (!getState()) return dialog.close();
    if (saving) return;
    if (editing && !getState().progress.extraPoints.some(a => a.id === editing.id))
      return open(null, true);
    preview();
    history();
  };
}
