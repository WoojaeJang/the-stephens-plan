import { cumulativeTable } from './result-scores.js';
import { testInfo, timedChallenge, seriesGames } from './test-games.js';
import { handButtons, hands, rpsMode, rpsRule } from './rps.js';
import { clockText, currentDraw, esc, phases, topics, teams, chance, valueLabel, topicTitle } from './poll.js';
import { optionText } from './quiz-options.js';
import { courses, serial, courseName, drawLabel, isRunning, winnerLabel, awarded } from './draw-shared.js';
import { pairOrder, singleCourses, fullRelay } from '../luck/courses.js';
import { capacity } from '../luck/collapse.js';
export const button = (cmd, label, attrs = '', primary = false) =>
  '<button type="button" data-cmd="' +
  cmd +
  '" ' +
  attrs +
  ' class="' +
  (primary ? 'primary' : '') +
  '">' +
  esc(label) +
  '</button>';
const opt = (value, label, current) =>
  '<option value="' +
  esc(value) +
  '" ' +
  (String(value) === String(current) ? 'selected' : '') +
  '>' +
  esc(label) +
  '</option>';
const options = (values, current) =>
  Object.entries(values)
    .map(([k, v]) => opt(k, v, current))
    .join('');
const panel = (title, body, aside = '') =>
  '<section class="panel"><div class="panel-head"><h2>' +
  esc(title) +
  '</h2>' +
  aside +
  '</div>' +
  body +
  '</section>';
const four = (fn) =>
  '<div class="quad">' +
  teams.map((t) => '<section class="team-card"><h3>' + t + '조</h3>' + fn(t) + '</section>').join('') +
  '</div>';
const checked = (yes) => (yes ? ' checked' : '');
const flagText = (p) => (p.actingLeader ? ' · 임시조장' : '') + (p.staff ? ' · S' : '');
function gameSetup(s) {
  const game = { PLATFORM: 1, QUIZ: 2, SILENT_ORDER: 3 }[s.scene];
  const title = s.phase === 'RULES' ? '게임 설명 중' : '게임 제목';
  const points = s.config.rankPointsByGame[game].join(' · ');
  const hint = game === 2
    ? '게임 시작 시 출전자와 소속 조가 고정됩니다. 제외 체크는 다음 게임과 추첨에도 이어집니다.'
    : '제외 체크는 해제할 때까지 투표 집계·게임·추첨에 적용됩니다.';
  let detail = '';
  if (game === 1)
    detail = '기본 ' + s.config.platformUnits.length + '라운드 · 진행 중 라운드 추가와 조기 종료가 가능합니다.';
  if (game === 2) detail = '문항을 열면 현재 문항까지 채점하고 조기 종료할 수 있습니다.';
  if (game === 2 && !s.progress.quizMethod)
    detail = '선택 3을 건너뛰었습니다. 조별 순위를 공개하려면 먼저 선택 3 투표를 진행하세요.';
  if (game === 3) {
    detail = '대표는 매번 마지막에 입장합니다. 확정한 라운드까지만 집계해 조기 종료할 수 있습니다.';
    if (!s.progress.published['2']) detail += ' 총점순은 퀴즈 순위 공개 후 사용하세요.';
    if (Object.keys(s.progress.chances).length === 4)
      detail += '　·　' + teams.map(t => t + '조 ' + chance[s.progress.chances[t]]).join(' · ');
  }
  const setup = '<div class="setup-info"><span>' + hint + '</span>' +
    (detail ? '<span>' + detail + '</span>' : '') + '</div>';
  return panel(title + ' · 출전자 확인',
    setup + (game === 3 && Object.keys(s.progress.chances).length < 4 ? chanceForm(s) : ''),
    '<span>1~4위 순위 점수　<strong>' + points + '점</strong></span>');
}

function chanceForm(s) {
  return '<p>각 조가 유형을 고르고 대표가 매 라운드 사용 여부를 정합니다. 조별 총 ' + s.config.chanceLimit +
    '회, 라운드당 1회까지.</p><p class="muted">권한　대표 혼자 · ' + s.config.authoritySeconds +
    '초 · 두 쌍 교환　　 소통　대표와 조원 1명 · ' + s.config.communicationSeconds + '초 · 한 쌍 교환</p>' +
    four((t) => '<select aria-label="' + t + '조 찬스" data-chance-team="' + t + '">' +
      opt('', '선택 대기', s.progress.chances[t] ?? '') + options(chance, s.progress.chances[t]) + '</select>') +
    '<div class="actions">' + button('choices', '조별 찬스 저장', '', true) +
    (Object.keys(s.progress.chances).length === 4 ? '<span>저장 완료 · 빔에 조별 선택이 표시됩니다.</span>' : '') + '</div>';
}
function roundBar(list, r, game) {
  return (
    '<div class="actions">' +
    list
      .map((x) =>
        button(
          'round',
          x.number + 'R' + (x.status === 'SKIPPED' ? ' 생략' : ['FINAL', 'RESULTS_SHOWN'].includes(x.status) ? ' ✓' : ''),
          'data-game="' + game + '" data-n="' + x.number + '"',
          x.number === r?.number,
        ),
      )
      .join('') +
    button('reset-round', r.number + 'R만 초기화', 'data-game="' + game + '" data-n="' + r.number + '"') +
    '</div>'
  );
}
function skippedRound(list, r) {
  return panel(r.number + '라운드 · 생략', roundBar(list, r, r.game) +
    '<p>점수와 찬스 횟수에 포함되지 않습니다. 다시 진행하려면 ‘' + r.number + 'R만 초기화’를 눌러 주세요.</p>');
}
function platformPanel(s, n) {
  const r = s.platform.find((x) => x.number === n) ?? s.platform[0];
  if (!r) return '';
  if (r.status === 'SKIPPED') return skippedRound(s.platform, r);
  const done = r.status === 'RESULTS_SHOWN';
  const ready = r.status === 'ATTEMPTS_SHOWN';
  const running = r.status === 'ROUND_RUNNING';
  const ended = r.status === 'ROUND_ENDED';
  const live = s.scene === 'PLATFORM' && s.activeRoundNo === r.number;
  let body =
    roundBar(s.platform, r, 1) +
    '<div class="scroll"><table id="platform-input" data-n="' +
    r.number +
    '"><thead><tr><th>조</th><th>이전 성공</th><th>도전 인원</th><th>성공 인원</th><th>기본값</th><th>공개 상태</th></tr></thead><tbody>' +
    teams
      .map((t) => {
        const v = r.draft.teams[t];
        const prev = s.platform.findLast((x) => x.number < r.number && x.status === 'RESULTS_SHOWN')?.confirmed.teams[t];
        return (
          '<tr data-team="' +
          t +
          '"><th>' +
          t +
          '조</th><td>' +
          (prev?.successCount ?? '—') +
          '</td><td><input aria-label="' +
          t +
          '조 도전" type="number" min="0" data-attempt ' + (running || ended ? 'disabled ' : '') + 'data-source="' +
          v.attemptSource +
          '" value="' +
          v.attemptCount +
          '"></td><td><input aria-label="' +
          t +
          '조 성공" type="number" min="0" data-success ' + (!done && !ended ? 'disabled ' : '') + 'value="' +
          (v.successCount ?? '') +
          '"></td><td data-source-label>' +
          (v.attemptSource === 'AUTO' ? '자동' : '직접 입력') +
          '</td><td>' +
          (done ? '성공 공개' : running ? '진행 중' : ended ? '성공 확인' : ready ? '도전 공개' : '미공개') +
          '</td></tr>'
        );
      })
      .join('') +
    '</tbody></table></div>';
  if (live || done || (s.scene === 'PLATFORM' && r.status === 'DRAFT')) {
    const actions = [];
    if (!running) actions.push(button('platform', '초안 저장', 'data-op="SAVE_DRAFT"'));
    if (done) actions.push(button('platform', '도전·성공 함께 재확정', 'data-op="CORRECT"', true));
    else if (live && running) {
      actions.push(`<strong class="round-clock" data-clock="${r.confirmed.endsAt}">${clockText(r.confirmed.endsAt)}</strong>`,
        button('flow', '타이머 종료 · 성공 입력', 'data-action="STOP_TIMER"', true));
    } else if (live && ended) {
      actions.push('<span class="muted">실패한 조의 성공 인원만 수정하세요.</span>',
        button('platform', '네 조 성공 인원 공개', 'data-op="CONFIRM_RESULTS"', true));
    } else if (live) {
      actions.push(button('platform', ready ? '도전 인원 재확정' : '도전 인원 확정', 'data-op="CONFIRM_ATTEMPTS"', !ready));
      if (ready) actions.push(button('flow', '게임 시작 · 1분', 'data-action="START_TIMER"', true));
    }
    body += '<div class="actions">' + actions.join('') + '</div>';
  }
  if (s.scene === 'PLATFORM')
    body +=
      '<div class="sub actions"><label>추가 라운드 1인 배점<input id="add-unit" type="number" min="1" value="' +
      s.platform.at(-1).unitPoints +
      '"></label>' +
      button('add-platform', s.platform.length === 5 ? '6라운드 추가 · A5' : '라운드 추가') +
      (s.platform.at(-1).number > s.activeRoundNo && s.platform.at(-1).status === 'DRAFT'
        ? button('delete-platform', '마지막 미진행 라운드 삭제', 'data-n="' + s.platform.at(-1).number + '"')
        : '') +
      '</div>';
  body +=
    '<section class="round-history"><h3>전체 라운드 성공 인원 기록</h3><div class="scroll"><table><thead><tr><th>조</th>' +
    s.platform.map((round) => '<th>' + round.number + 'R</th>').join('') +
    '</tr></thead><tbody>' +
    teams
      .map(
        (t) =>
          '<tr><th>' +
          t +
          '조</th>' +
          s.platform
            .map((round) => '<td>' + (round.status === 'SKIPPED' ? '생략' : round.confirmed?.teams[t]?.successCount ?? '—') + '</td>')
            .join('') +
          '</tr>',
      )
      .join('') +
    '</tbody></table></div></section>';
  return panel(
    '최후의 발판 · ' + r.number + '라운드' + (r.number <= 6 ? ' · A' + (r.number - 1) : ''),
    body,
    '<span class="tag">' + esc(phases[r.status]) + ' · 1인 ' + r.unitPoints + '점</span>',
  );
}
function lineupEditor(s, r) {
  const setup = r.status === 'SETUP';
  const members = s.progress.members[3];
  const groups = teams.map((t) => members.filter((m) => m.teamNo === t));
  const cap = Math.min(...groups.map((group) => group.length));
  const previous = s.order.findLast((x) => x.number < r.number && x.status === 'FINAL')?.confirmed.lineup;
  const lineup = r.draft.lineup[1] ? r.draft.lineup : previous;
  const size = lineup?.[1]?.length ?? cap;
  const topicsAndDirection = setup
    ? '<label>주제<select id="topic">' +
      options(topics, r.draft.topic) +
      '</select></label><label>방향<select id="direction">' +
      options({ ASC: '작은 값부터', DESC: '큰 값부터' }, r.draft.direction) +
      '</select></label>'
    : '';
  const editor =
    '<div id="lineup"><div class="row lineup-controls">' +
    topicsAndDirection +
    '<label>조별 출전 인원<select id="lineup-size">' +
    Array.from({ length: cap }, (_, i) => opt(i + 1, i + 1 + '명', size)).join('') +
    '</select></label>' +
    button('lineup', setup ? '출전자·주제 저장' : '출전자 변경 저장', 'data-n="' + r.number + '"', true) +
    button('reset-lineup', '변경 취소') +
    '</div><p class="lineup-hint" role="status">최대 ' +
    cap +
    '명 · 각 조의 고정 대표를 포함하세요. 대표 외 전원이 뒤돌면 주제를 공개하세요.</p>' +
    four(
      (t) =>
        '<span class="lineup-count">' +
        size +
        ' / ' +
        size +
        '명</span>' +
        groups[t - 1]
          .map(
            (m, i) =>
              '<label class="check"><input type="checkbox" data-team="' +
              t +
              '" value="' +
              m.id +
              '"' +
              checked(lineup ? lineup[t].includes(m.id) : i < size) +
              '>' +
              esc(m.name) +
              '</label>',
          )
          .join(''),
    ) +
    '</div>';
  return setup
    ? editor
    : '<details class="lineup-change"><summary>조별 ' +
        size +
        '명 출전 · 출전 인원 변경</summary>' +
        editor +
        '</details>';
}
function orderPanel(s, n) {
  const r = s.order.find((x) => x.number === n) ?? s.order[0];
  if (!r) return '';
  if (r.status === 'SKIPPED') return skippedRound(s.order, r);
  let body = roundBar(s.order, r, 3);
  const live = s.scene === 'SILENT_ORDER' && s.activeRoundNo === r.number;
  const draft = r.draft;
  if (!['MARKING', 'FINAL'].includes(r.status) && (r.status !== 'SETUP' || !live))
    body +=
      '<p class="muted">' +
      esc(topics[draft.topic]) +
      ' · ' +
      (draft.direction === 'ASC' ? '작은 값부터' : '큰 값부터') +
      '</p>';
  if (live && ['SETUP', 'ALIGNING', 'CHANCE'].includes(r.status)) body += lineupEditor(s, r);
  if (r.status === 'ALIGNING') {
    const total = draft.lineup[1].length;
    const turn = draft.turn || total;
    body += '<p><strong>' + (turn === total ? '마지막 · 대표 입장' : turn + '번째 입장') +
      '　' + turn + ' / ' + total + '</strong>　' + (turn === total
        ? '네 조 대표가 모두 줄에 섰으면 찬스 사용 여부를 확인하세요.'
        : '주제는 읽지 마세요. 네 조가 모두 자리를 잡으면 다음 차례로 넘기세요.') + '</p>';
  }
  if (r.status === 'CHANCE') {
    body += '<p>각 조 대표가 사용을 결정합니다. 권한은 대표 혼자, 소통은 대표와 조원 한 명만 상의합니다. 네 조의 줄이 고정되면 정답을 공개하세요.</p>';
    body += four((t) => {
      const used = draft.chanceUsed.includes(t),
        total = s.order.filter((x) => x.status !== 'SKIPPED' && x.draft.chanceUsed.includes(t)).length;
      return (
        '<p>' +
        chance[s.progress.chances[t]] +
        ' · 잔여 ' +
        (s.config.chanceLimit - total) +
        '회</p>' +
        button(
          'use-chance',
          used ? '이번 사용 취소' : '이 조 찬스 사용',
          'data-team="' + t + '" data-used="' + !used + '" data-n="' + r.number + '"' +
            (!used && (total >= s.config.chanceLimit || !live) ? ' disabled' : ''),
        )
      );
    });
  }
  if (['MARKING', 'FINAL'].includes(r.status)) {
    const all = Object.values(draft.entries).flat(),
      remaining = all.filter((e) => !e.mark).length;
    body = '<div class="marking-toolbar">' + body +
      '<div class="actions marking-head"><h3>' +
      esc(topicTitle(draft.topic, draft.direction)) +
      '</h3><p>채점 완료 ' +
      (all.length - remaining) +
      '/' +
      all.length +
      '명 · 미채점 ' +
      remaining +
      '명</p>' +
      button('order-confirm', r.status === 'FINAL' ? '정정 결과 재확정' : '라운드 점수 확정',
        'data-n="' + r.number + '" ' + (remaining ? 'disabled' : ''), true) +
      '</div></div>' +
      four((t) => {
        const entries = draft.entries[t],
          correct = entries.filter((e) => e.mark === 'O').length;
        const deduction = Object.values(draft.penalties)
          .filter((p) => p.teamNo === t)
          .reduce((sum, p) => sum + p.points, 0);
        const raw = correct * r.unitPoints,
          score = Math.max(s.config.orderFloor ?? -Infinity, raw - deduction);
        const common = 'data-team="' + t + '" data-n="' + r.number + '" ';
        return (
          '<small>정답 ' + correct + '/' + entries.length + ' · ' +
          (deduction ? raw + '−' + deduction + '=' : '') + score + '점</small><div class="actions">' +
          ['O', 'X'].map((v) => button('mark', '전체 ' + v, common + 'data-mark="' + v + '"')).join('') +
          '</div>' +
          entries
            .map(
              (e, i) =>
                '<div class="mark-row" data-verdict="' +
                (e.mark ?? '') +
                '"><span>' +
                (i + 1) +
                ' ' +
                esc(e.name) +
                '<small>' +
                esc(valueLabel(draft.topic, e.value)) +
                ' · ' +
                e.range.from +
                (e.range.to === e.range.from ? '' : '~' + e.range.to) +
                '번</small></span>' +
                ['O', 'X']
                  .map(
                    (v) =>
                      '<button type="button" data-cmd="mark" ' +
                      common +
                      ' data-id="' +
                      e.id +
                      '" data-mark="' +
                      v +
                      '" class="' +
                      (v === e.mark ? 'is-' + v.toLowerCase() : '') +
                      '">' +
                      v +
                      '</button>',
                  )
                  .join('') +
                '</div>',
            )
            .join('')
        );
      });
  }
  if (r.status !== 'SETUP') {
    body +=
      '<div class="sub penalties"><h3>반칙 감점</h3><div class="row"><label>조<select id="pen-team">' +
      teams.map((t) => opt(t, t + '조')).join('') +
      '</select></label><label>사유<input id="pen-reason" placeholder="예: 정렬 중 대화"></label><label>감점<input id="pen-points" type="number" min="1" value="1"></label>' +
      button('penalty', '감점 기록', 'data-n="' + r.number + '"') +
      '</div>' +
      Object.entries(draft.penalties)
        .map(
          ([id, p]) =>
            '<div class="row"><span>' +
            p.teamNo +
            '조 · ' +
            esc(p.reason) +
            ' · −' +
            p.points +
            '점</span>' +
            button('edit-penalty', '수정', 'data-id="' + esc(id) + '" data-n="' + r.number + '"') +
            button('cancel-penalty', '취소', 'data-id="' + esc(id) + '" data-n="' + r.number + '"') +
            '</div>',
        )
        .join('') +
      '</div>';
  }
  return panel(
    '침묵의 정렬 · ' + r.number + '라운드',
    body,
    '<span class="tag">' + esc(phases[r.status]) + '</span>',
  );
}
function scoringGuide(s) {
  const rules = [
    ['최후의 발판', '최근 라운드부터 성공 인원 비교'],
    ['찰나의 판단', '반올림 전 점수 → 조별 정답률'],
    ['침묵의 정렬', '총 감점이 적은 조 → 최근 라운드부터 정답 인원 비교'],
  ];
  const games = rules.map(([name, rule], i) => {
    const cells = s.config.rankPointsByGame[i + 1].map(n => `<td>${n}점</td>`).join('');
    return `<tr><th>${i+1}　${name}</th>${cells}<td>${rule}</td></tr>`;
  }).join('');
  return panel('게임별 순위 점수', `<div class="scroll"><table class="rank-table rank-guide">
    <thead><tr><th>게임</th><th>1위</th><th>2위</th><th>3위</th><th>4위</th><th>원점수 동점 판정</th></tr></thead>
    <tbody>${games}</tbody></table></div>
    <p>세 게임의 순위 점수와 추가 점수를 합산합니다. 종합 동점은 게임 3 순위로 판정합니다. 생략한 라운드는 제외합니다.</p>
    <p>모든 기록이 같을 때 적용할 사전 추첨 순서　<strong>${s.progress.tiePriority.join('조 → ')}조</strong></p>`);
}

function rankingTable(s, scope, result) {
  const final = scope === 'final';
  const labels = final ? ['게임 1', '게임 2', '게임 3', '추가 점수', '종합 총점'] : ['게임 원점수', '순위 점수'];
  const rows = result.rows.map(r => {
    const cells = final
      ? [1, 2, 3].map(g => s.progress.published[g]?.find(row => row.teamNo === r.teamNo)?.points ?? 0).concat(s.scoreboard.extras[r.teamNo], r.score)
      : [r.score, r.points];
    return `<tr><td>${r.rank}위</td><th>${r.teamNo}조</th>${cells.map(n => `<td>${n}점</td>`).join('')}</tr>`;
  }).join('');
  const decisions = result.decisions.length
    ? `<p class="rank-decisions">동점 판정　${result.decisions.map(esc).join('　 /　 ')}</p>` : '';
  return `<div class="scroll"><table class="rank-table"><thead><tr><th>순위</th><th>조</th>
    ${labels.map(name => `<th>${name}</th>`).join('')}</tr></thead><tbody>${rows}</tbody></table></div>${decisions}`;
}

function scorePanel(s, scope) {
  const a = s.standings[scope];
  if (!a) return '';
  if (s.phase === 'CUMULATIVE' && s.scene === 'RESULT_' + scope && !s.progress.dirty.includes(scope)) {
    const games = {};
    for (const key of ['1', '2']) {
      if (Number(key) > Number(scope) || !s.progress.published[key] || s.progress.dirty.includes(key)
          || s.progress.pendingResults.includes(key)) continue;
      games[key] = Object.fromEntries(s.progress.published[key].map(row => [row.teamNo, row.points]));
    }
    return panel('누적 점수표 · 빔 공개 중', '<div class="scroll">' +
      cumulativeTable(games, s.scoreboard.extras) + '</div><p>게임별 순위 점수에 연습 보너스와 추가 지급 점수를 합산했습니다.</p>');
  }
  const locked = scope === '2' && !!s.quizLockedAt && !!s.progress.published['2'];
  const individualFirst = scope === '2' && s.scene === 'RESULT_2' && s.phase === 'READY';
  let body = '';
  if (scope === '1' || scope === '3') {
    const list = scope === '1' ? s.platform : s.order;
    const labels = items => items.map(r => r.number + 'R').join(' · ');
    const last = s.progress.gameEnds[scope] ?? list.length;
    const skipped = list.filter(r => r.status === 'SKIPPED');
    const confirmed = list.filter(r => ['RESULTS_SHOWN','FINAL'].includes(r.status));
    const scored = confirmed.filter(r => r.number <= last);
    const excluded = confirmed.filter(r => r.number > last);
    const pending = list.length - confirmed.length - skipped.length;
    body = '<p><strong>집계　' + labels(scored) + '</strong>' +
      (skipped.length ? '　 /　 생략　' + labels(skipped) : '') +
      (excluded.length ? '　 /　 기록 보관 · 집계 제외　' + labels(excluded) : '') +
      (pending ? '　 /　 미확정 ' + pending + '개 제외' : '') + '</p>';
  }
  if (scope === '2') {
    const last = s.progress.gameEnds[2] ?? s.config.quizItems.length;
    const keys = new Set(s.config.quizItems.slice(0, last).map(item => item.key));
    const count = s.quiz.filter(q => q.status !== 'OPEN' && keys.has(q.key)).length;
    body = '<p><strong>집계　' + count + ' / ' + s.config.quizItems.length + '문항</strong>' +
      (count < s.config.quizItems.length ? '　·　' + last + '번까지 채점한 문항만 반영' : '') + '</p>';
  }
  body += rankingTable(s, scope, a.result);
  if (scope !== 'final' && s.progress.votes.VOTE_1 === '경쟁') {
    const names = rows => rows.map(r => r.teamNo + '조').join(' · ');
    body += '<p>이번 게임 기준　<strong>천국조　' + names(a.result.rows.slice(0, 2)) +
      '</strong>　 /　 <strong>연옥조　' + names(a.result.rows.slice(2)) + '</strong></p>';
  }
  if (!locked && a.result.fallbackGroups.length)
    body +=
      '<details class="sub"><summary>모든 기록이 같은 조의 순서 정정</summary>' +
      a.result.fallbackGroups
        .map((g) => {
          const current = s.progress.tieOrders[g.key] ?? g.teams;
          return (
            '<label>' +
            g.teams.join('·') +
            '조　높은 순서부터<input data-tie="' +
            scope +
            '" value="' +
            current.join(', ') +
            '"></label>'
          );
        })
        .join('') +
      button('ties', '정정한 순서 저장', 'data-scope="' + scope + '"') +
      '</details>';
  const pending = s.progress.pendingResults?.includes(scope) && s.progress.published[scope];
  if (!individualFirst && (!locked || (pending && s.scene === 'RESULT_2')))
    body +=
      '<div class="actions">' +
      button(
        'publish',
        scope === '2' ? '조별 순위 공개' : pending ? '순위 다시 공개' : s.progress.published[scope] ? '정정 결과 다시 공개' : '순위 공개',
        'data-scope="' + scope + '"',
        true,
      ) +
      '</div>';
  return panel(
    scope === '2' ? '퀴즈 조별 순위 · ' + (s.progress.quizMethod === 'MEAN' ? '평균' : '중앙값')
      : scope === 'final' ? '최종 순위' : '게임 ' + scope + ' 순위',
    body,
    locked
      ? '<span class="tag">퀴즈 잠금</span>'
      : s.progress.dirty.includes(scope)
        ? '<span class="chip">재공개 필요</span>'
        : '',
  );
}
function rpsPanel(d, board) {
  const rules = d.rpsRules;
  const mode = (key, active, title) => `<button type="button" data-cmd="draw-rps-option"
    data-key="${key}" data-value="${active}" aria-pressed="${rules[key] === active}">${title}</button>`;
  let main, tip;
  if (!isRunning(d)) {
    main = `<div class="rps-group"><b>스테파노</b>${mode('randomHost',false,'직접 선택')}${mode('randomHost',true,'무작위 선택')}</div>
      <div class="rps-group"><b>생존 조건</b>${mode('tiesSurvive',false,'승리만')}${mode('tiesSurvive',true,'승리 + 무승부')}</div>`;
    tip = (rules.randomHost ? '시작하면 서버가 매 라운드 스테파노의 손을 뽑습니다.' : '시작한 뒤 내 손을 먼저 고르고 선택 완료를 누르세요.') +
      ' 게임 종료 시 남은 사람이 모두 당첨됩니다.';
  } else if (!board) {
    main = '<strong>라운드 정보 없음</strong>';
    tip = '테스트를 중단하고 다시 시작하세요.';
  } else if (board.phase === 'OPEN') {
    main = `<strong>${board.round}라운드 · ${rpsRule(rules)}</strong>
      <button data-cmd="draw-rps-close">선택 마감</button>`;
    tip = '15초 뒤 자동 마감됩니다. 미응답자는 탈락하며 생존자가 없으면 같은 인원으로 재대결합니다.';
  } else if (d.series && board.reserved) {
    const waiting = board.players.filter(id => !board.reserved.includes(id));
    main = '<strong>생존 ' + board.reserved.length + '명 · 빈자리 ' + (3-board.reserved.length) + '명</strong>' +
      '<details class="volunteers"><summary>직전 참가자 중 희망자 선택</summary><div>' +
      waiting.map(id => '<label><input type="checkbox" data-volunteer value="' + id + '">' +
        esc(winnerLabel(d,id)) + '</label>').join('') + '</div></details>';
    tip = '생존자는 그대로 진출합니다. 빈자리 수보다 많은 희망자를 선택하면 무작위로 뽑습니다.';
  } else if (d.series && board.qualified) {
    main = '<strong>예선 종료 · ' + board.players.length + '명 생존</strong>';
    tip = '예선 통과자를 확정해 다음 순서로 진행하세요.';
  } else {
    const n = board.round + 1;
    main = `<strong>${board.replay ? '재대결' : n + '라운드'} · ${rpsRule(rules)}</strong>
      ${rules.randomHost ? '' : '<div class="rps-group">' + handButtons(true) + '</div>'}
      <button class="primary" data-cmd="draw-rps-open" ${rules.randomHost ? '' : 'disabled'}>
        ${rules.randomHost ? '무작위로 ' + n + '라운드 시작' : '선택 완료 · ' + n + '라운드 시작'}</button>`;
    const last = board.round ? '스테파노는 ' + hands[board.host] + ' · ' : '';
    tip = last + (board.replay ? '모두 탈락해 직전 생존자로 다시 진행합니다.' :
      board.round ? '현재 ' + board.players.length + '명으로 계속하거나 게임 종료로 당첨자를 확정하세요.' :
      '스테파노의 손은 참가자 선택이 마감될 때까지 공개되지 않습니다.');
  }
  if (d.series && !board?.qualified && !board?.reserved) tip = board?.replay ? '세 명 미만이 남아 같은 참가자로 재대결합니다.' :
    '승리와 무승부가 생존합니다. 두 판을 마치거나 세 명이 남으면 예선이 끝납니다.';
  return `<section class="panel draw-panel rps-panel">
    <div class="draw-top collapse-settings">${main}<span id="draw-status" role="status"></span></div>
    <small>${rpsMode(rules)}　·　${tip}</small></section>`;
}

function testPanel(d, board) {
  const { rule, result, ranked } = testInfo(d);
  if (d.noWinner) return '<section class="panel draw-panel collapse-results"><strong>당첨자 없음</strong>　유효한 기록이 없습니다.</section>';
  const survivors = d.winner != null ? [d.winner] : d.survivors;
  if (survivors.length) {
    const names = survivors.map((id, i) =>
      (ranked ? (i + 1) + '위 · ' : '') + esc(winnerLabel(d, id))).join('　/　');
    return `<section class="panel draw-panel collapse-results">
      <strong>최종 ${result} ${survivors.length}명</strong>　테스트 전용
      <div>${names}</div></section>`;
  }
  if (d.testGame === 'RPS') return rpsPanel(d, board);
  const count = d.members.length - d.excluded.length;
  const max = Math.min(d.testGame === 'UNIQUE' ? 50 : capacity, Math.max(1, Math.min(count, capacity) - 1));
  const control = isRunning(d) ? `${d.survivorLimit}명` :
    `<select id="survivor-limit" aria-label="최종 ${result} 인원" ${max === 1 ? 'disabled' : ''}>
      ${Array.from({ length: max }, (_, i) => opt(i + 1, (i + 1) + '명', d.survivorLimit)).join('')}
    </select>`;
  return `<section class="panel draw-panel">
    <div class="draw-top collapse-settings">
      <strong>${rule}</strong>
      <label>최종 ${result} 인원 ${control}</label><span id="draw-status" role="status"></span>
    </div>
    <small>테스트 전용 · ${timedChallenge(d.testGame) ? '조기 종료 시 유효한 기록만 집계합니다.' : '지정한 인원만 선정합니다.'} 정규·추가 경품 기록에는 반영되지 않습니다.</small>
  </section>`;
}

function seriesPanel(s,d) {
  const p = d.series, rows = d.members.filter(m => !d.excluded.includes(m.id));
  const original = s.progress.draws.find(item => item.id === d.id);
  const people = original.members.filter(m => !original.excluded.includes(m.id));
  const names = ids => ids.map(id=>esc(winnerLabel(original,id))).join('　·　');
  const leading = ids => names(ids.slice(0,2)) + (ids.length > 2 ? ' 외 ' + (ids.length - 2) + '명' : '');
  const kind = p.kind;
  if (kind === 'RPS' && isRunning(d)) return rpsPanel(d,s.rps);
  const stages = {GATE:'운명의 문 → 붕괴의 순간 → 오프라인 결승', COLLAPSE:'세 명이 남으면 무대로 불러 주세요.',
    BLACK_HOLE:'절반 생존 → 마블 룰렛 ① → ② → ③ → ④', RPS:'승리·무승부로 두 판 생존 → 왕관 세 개 → 장기자랑',
    CROWN:'40초 뒤 왕관을 가진 세 명이 장기자랑에 참여합니다.'};
  const limit = (kind === 'BLACK_HOLE' || kind === 'GATE') ?
    Math.max(kind === 'GATE' ? 3 : 1,Math.ceil(rows.length/2)) : 3;
  let head = d.slot === 2 ? '미니게임 천국' : kind ? stages[kind] : '최종 레이스 · ① → ② → ③ → ④';
  let info = kind && !['RPS','RACE'].includes(kind) ? '선발 ' + limit + '명' : '';
  let extra = '';
  if (d.slot === 2) {
    const number = p.rounds.length;
    info = seriesGames.map((g,i) => (i<number?'✓ ':'') + testInfo({testGame:g}).name).join('　›　');
    if (p.step === 'READY') head = testInfo(d).name;
    else if (p.step === 'RESULT') {
      const best = p.rounds.at(-1).results.filter(t=>t.rank===1);
      head = best.length ? (best.length>1?'종목 공동 1위　':'종목 1위　') +
        leading(best.map(t=>t.id)) + '　+' + best[0].points + '점' : '전원 0점';
    } else {
      const leaders = p.totals.filter(t=>t.rank===1);
      head = d.winner ? '경품 수상　' + names([d.winner]) : !leaders.length ? '아직 득점자가 없습니다' :
        (leaders.length>1?'공동 1위　':'현재 1위　') + leading(leaders.map(t=>t.id));
      if (leaders.length) head += '　' + leaders[0].points + '점';
    }
  } else if (p.step === 'STAGE' || p.step === 'DONE') {
    const finished = p.step === 'DONE';
    head = finished ? '최종 수상　' + names(awarded(d)) : '무대 진출　' + names(p.finalists);
    info = finished ? '수상 기록 저장 완료' : d.slot === 4 ? '오프라인 대결 후 승자 한 명을 지정하세요.' : '장기자랑이 끝나면 세 명의 수상을 확정하세요.';
    if (d.slot === 4) {
      extra = '<select id="stage-winner" aria-label="결승 승자">' + opt('', '승자 선택', d.winner ?? '') +
        p.finalists.map(id=>opt(id,winnerLabel(original,id),d.winner)).join('') + '</select>' +
        (finished ? '<button data-cmd="draw-series" data-action="AWARD">승자 정정</button>' : '');
    }
    if (!finished) extra += '<details class="stage-replace"><summary>출전자 교체</summary><div>' +
      p.finalists.map(id=>'<select data-finalist aria-label="무대 진출자">' +
        people.map(m=>opt(m.id,winnerLabel(original,m.id),id)).join('')+'</select>').join('') +
      '<button data-cmd="draw-series" data-action="FINALISTS">명단 변경 · 공개</button></div></details>';
  } else if (p.step === 'QUALIFIED') {
    head = '예선 통과 ' + rows.length + '명';
    info = '통과자만 다음 단계로 넘어갑니다. 다른 추첨과 본게임 명단은 유지됩니다.';
  } else if (p.kind === 'RPS') info = '사회자가 먼저 손을 선택합니다.';
  const status = p.step === 'READY' ? '<span id="draw-status" role="status"></span>' : '';
  return '<section class="panel draw-panel series-panel"><div class="draw-top"><strong>'+head+'</strong>'+extra+status+
    '</div><small>'+info+'</small></section>';
}

function drawPanel(s) {
  const d = currentDraw(s);
  const running = isRunning(d);
  if (s.progress.collapseTest) return testPanel(d, s.rps);
  if (d.series && (d.series.kind || !d.winner)) return seriesPanel(s,d);
  const rows = d.members.filter((m) => !d.excluded.includes(m.id));
  const recommended = d.bonusNo ? null : d.slot === 3 ? 5 : pairOrder[d.slot - 1];
  const picks = (indices) => indices.map((i) => {
    const suggested = i === recommended;
    return `<button type="button" data-cmd="draw-course" data-course="${i}"
      class="course ${suggested ? 'suggested' : ''}" aria-pressed="${d.courseIndex === i}">
      ${i < 4 ? `<span>${serial(i + 1)}</span>` : ''}${courses[i]}${suggested ? '<small>추천</small>' : ''}
    </button>`;
  }).join('');
  const controls = `<div class="courses pairs">${picks(pairOrder)}</div>
    <div class="courses">${picks(d.bonusNo ? [...singleCourses, fullRelay] : singleCourses)}</div>`;
  const manual =
    running || !rows.length
      ? ''
      : `<details class="manual-draw">
    <summary>${d.winner ? '당첨자 정정' : '비상 수동 입력'}</summary>
    <div class="row"><select id="winner" aria-label="당첨자">
    ${opt('', d.winner ? '당첨 취소 후 재준비' : '당첨자 선택', d.winner ?? '')}
    ${rows.map((m) => opt(m.id, s.drawLabels[m.id], d.winner)).join('')}</select>
    ${button('winner', '저장 · 공개')}</div></details>`;
  const body = d.winner
    ? `<div class="draw-winner"><b>WINNER</b> <strong>${esc(winnerLabel(d))}</strong>
      <span>${d.courseIndex == null ? '수동 입력' : courseName(d.courseIndex)} · 저장 완료</span></div>`
    : `<div class="draw-top"><strong>${running ? courseName(d.courseIndex) : '추첨 코스 선택'}</strong>
        <span id="draw-status" role="status"></span></div>
       ${running ? '' : controls}`;
  return `<section class="panel draw-panel">${body}${manual}</section>`;
}

function drawHistory(s) {
  const completed = s.progress.draws.filter((d) => awarded(d).length);
  if (!completed.length) return panel('추첨 기록', '<p>아직 확정된 당첨자가 없습니다.</p>');
  const rows = completed
    .map(
      (d) => `<tr>
    <td>${d.bonusNo ? '추가 ' + serial(d.bonusNo) : d.slot ? drawLabel(d) + ' / 6' : drawLabel(d)}</td>
    <td>${d.series ? ({2:'미니게임 천국',4:'오프라인 결승',5:'블랙홀 → ①②③④',6:'장기자랑'})[d.slot] : d.courseIndex == null ? '수동 입력' : courseName(d.courseIndex)}</td>
    <td>${d.members.length - d.excluded.length}명</td>
    <td><strong>${awarded(d).map(id=>esc(winnerLabel(d,id))).join(' · ')}</strong></td></tr>`,
    )
    .join('');
  return panel(
    '당첨 ' + completed.length + '건',
    '<div class="scroll"><table><thead><tr><th>회차</th><th>코스</th><th>대상</th><th>당첨자</th></tr></thead><tbody>' +
      rows +
      '</tbody></table></div>',
  );
}

function quizHistory(s) {
  if (!s.quiz.length) return '';
  return panel(
    '문항별 정답 기록',
    '<div class="scroll"><table><thead><tr><th>문항</th><th>정답</th><th>조작</th></tr></thead><tbody>' +
      s.quiz
        .map(
          (q) =>
            '<tr><td>' +
            (s.config.quizItems.findIndex((x) => x.key === q.key) + 1) +
            '. ' +
            esc(q.content.text) +
            '</td><td><select id="key-' +
            q.id +
            '" ' +
            (s.quizLockedAt ? 'disabled' : '') +
            '>' +
            q.content.options
              .map((o, i) => opt(o.id, optionText(q.content.options, i), q.correctId))
              .join('') +
            '</select></td><td>' +
            (!s.quizLockedAt && q.status !== 'OPEN'
              ? button('key', '정답 정정', 'data-id="' + q.id + '"') +
                (q.status === 'REVEALED' &&
                (s.scene === 'RESULT_2' || (s.scene === 'QUIZ' && s.phase === 'REVEALED'))
                  ? button('show-key', '문항 재공개', 'data-id="' + q.id + '"')
                  : '')
              : '—') +
            '</td></tr>',
        )
        .join('') +
      '</tbody></table></div>',
  );
}
function rosterPanel(s, edit) {
  const p = s.participants.find((x) => x.person.id === edit)?.person ?? {};
  let form = '';
  if (edit !== null)
    form = panel(
      edit === 0 ? '참가자 등록' : '참가자 수정',
      '<form id="roster-form" data-id="' +
        edit +
        '"><div class="grid">' +
        [
          ['name', '이름', 'text'],
          ['phone', '전화번호', 'tel'],
          ['birthDate', '생년월일', 'date'],
          ['feastDay', '축일 (월-일)', 'text'],
        ]
          .map(
            ([k, label, type]) =>
              '<label>' +
              label +
              '<input name="' +
              k +
              '" type="' +
              type +
              '" value="' +
              esc(p[k]) +
              '" ' +
              (k === 'name' ? 'required' : '') +
              '></label>',
          )
          .join('') +
        [
          ['teamNo', '행사조'],
          ['exchangeTeamNo', '교류조'],
        ]
          .map(
            ([k, label]) =>
              '<label>' +
              label +
              '<select name="' +
              k +
              '">' +
              opt('', '미배정', p[k] ?? '') +
              teams.map((t) => opt(t, t + '조', p[k])).join('') +
              '</select></label>',
          )
          .join('') +
        '<label>참석 상태<select name="attendance">' +
        options({ CONFIRMED: '확정', PENDING: '미정', ABSENT: '불참' }, p.attendance ?? 'CONFIRMED') +
        '</select></label><label>구분<select name="groupType">' +
        options({ EXCHANGE: '교류조원', ADDITIONAL: '추가 참석' }, p.groupType ?? 'ADDITIONAL') +
        '</select></label>' +
        '<label class="check"><input type="checkbox" name="actingLeader"' +
        checked(p.actingLeader) +
        '>임시조장</label><label class="check"><input type="checkbox" name="staff"' +
        checked(p.staff) +
        '>스태프 S</label></div>' +
        (edit
          ? '<div class="session-status"><strong>접속 관리</strong><span data-online="' +
            edit +
            '">' +
            (s.participants.find((x) => x.person.id === edit)?.online ? '접속' : '미접속') +
            '</span></div>'
          : '') +
        '<div class="actions"><button class="primary">명단 저장</button>' +
        (edit
          ? button('reset', '세션 초기화', 'data-id="' + edit + '"') +
            button('archive', '명단에서 삭제', 'data-id="' + edit + '"')
          : '') +
        button('close-person', '닫기') +
        '</div></form>',
    );
  if (edit !== null) return form;
  return panel(
    '참가자 명단',
    '<p>참여를 잠시 제외하려면 진행 화면의 제외 칸을 사용하세요. 체크를 풀면 다음 단계부터 다시 참여합니다.</p>' +
    '<div class="scroll"><table><thead><tr><th>이름</th><th>행사조</th><th>구분</th><th>참석</th><th>접속</th><th>관리</th></tr></thead><tbody>' +
      s.participants
        .map((x) => {
          const p = x.person;
          return (
            '<tr><td>' +
            esc(p.name + flagText(p)) +
            '</td><td>' +
            (p.teamNo ?? '미배정') +
            '</td><td>' +
            (p.exchangeTeamNo ? '교류 ' + p.exchangeTeamNo + '조' : '추가') +
            '</td><td>' +
            { CONFIRMED: '확정', PENDING: '미정', ABSENT: '불참' }[p.attendance] +
            (s.progress.exclusions.includes(p.id) ? ' · 제외' : '') +
            '</td><td data-online="' +
            p.id +
            '">' +
            (x.online ? '접속' : '—') +
            '</td><td class="table-actions">' +
            button('person', '수정', 'data-id="' + p.id + '"') +
            button('reset', '세션 초기화', 'data-id="' + p.id + '"') +
            button('archive', '명단에서 삭제', 'data-id="' + p.id + '"') +
            '</td></tr>'
          );
        })
        .join('') +
      '</tbody></table></div>',
    button('person', '참가자 등록', 'data-id="0"', true),
  );
}
export function panels(s, tab, ui) {
  if (tab === 'mc') return panel('휴대폰으로 대본 보기',
    (s.joinUrl
      ? '<img class="mc-qr" src="/api/admin/mc-qr?u=' + encodeURIComponent(s.joinUrl) + '" alt="사회자 전용 QR" />' +
        '<p class="join-info">연결 주소　' + esc(new URL(s.joinUrl).host) + '</p>' +
        '<p>사회자 휴대폰으로 이 QR을 찍어 주세요. 서버를 다시 켜거나 주소가 바뀌면 새 QR을 찍어 주세요.</p>'
      : '<p>휴대폰접속.bat에서 발급된 주소가 자동 등록되면 여기에 사회자 전용 QR이 나타납니다.</p>') +
    '<p>대본은 현재 순서를 자동으로 따라갑니다. 대본에서 앞뒤로 이동해도 빔과 참가자 화면은 그대로입니다.</p>' +
    '<div class="actions"><a href="/mc" target="_blank" rel="noopener">노트북에서 대본 열기 ↗</a></div>');
  if (tab === 'winners') return drawHistory(s);
  if (tab === 'live' && s.progress.activeBonusId != null) return drawPanel(s);
  if (tab === 'roster') return rosterPanel(s, ui.person);
  if (tab === 'history')
    return (
      platformPanel(s, ui.round[1]) + orderPanel(s, ui.round[3]) + quizHistory(s) ||
      panel('라운드 기록', '<p>첫 게임이 시작되면 기록이 나타납니다.</p>')
    );
  if (tab === 'scores')
    return scoringGuide(s) + Object.keys(s.standings).map(k => scorePanel(s, k)).join('');
  if (tab === 'settings')
    return (
      panel(
        '휴대폰 접속 · 입장 QR',
        (s.joinUrl
          ? '<p class="join-info"><a href="' +
            esc(s.joinUrl) +
            '" target="_blank" rel="noopener">' +
            esc(s.joinUrl) +
            '</a></p><div class="actions">' +
            button('copy-join', '참가자 링크 복사', '', true) +
            button('qr', s.qrLarge ? '빔 QR 축소' : '빔 QR 확대') +
            '</div>'
          : '<p>노트북에서 <strong>휴대폰접속.bat</strong>를 실행하세요. 연결되면 빔 오른쪽 위에 입장 QR이 표시됩니다.</p>') +
          '<p>휴대폰접속.bat가 새 주소를 등록하면 빔과 사회자 대본 QR이 함께 바뀝니다. 필요하면 아래에서 직접 바꿀 수 있습니다.</p>' +
          '<form id="url-form"><label>HTTPS 주소 직접 입력<input class="long" name="url" type="url" value="' +
          esc(s.joinUrl) +
          '" placeholder="https://행사주소" required></label><div class="actions"><button class="primary">주소 저장 · QR 생성</button>' +
          '</div></form>',
      ) + panel('실행 중인 행사 폴더', '<p class="path">' + esc(s.directory) + '</p>' +
        (s.sampleQuiz ? '<p>기본 예시 퀴즈 20문항을 사용 중입니다.</p>' : '') +
        '<p>처음 실행할 때만 JSON을 읽습니다. 명단은 참가자 관리에서 수정할 수 있습니다.</p>')
    );
  if (s.scene === 'CHOICE_4') return panel('선택 4 · 권한과 소통', chanceForm(s));
  if (['SETUP', 'RULES'].includes(s.phase) && !s.activeRoundNo && ['PLATFORM', 'QUIZ', 'SILENT_ORDER'].includes(s.scene))
    return gameSetup(s);
  if (s.scene.startsWith('DRAW_')) return drawPanel(s);
  if (s.scene === 'PLATFORM') return platformPanel(s, ui.round[1] ?? s.activeRoundNo);
  if (s.scene === 'SILENT_ORDER') return orderPanel(s, ui.round[3] ?? s.activeRoundNo);
  if (s.scene.startsWith('RESULT_') || s.scene === 'FINAL' || s.scene === 'END') {
    const scope = s.scene.startsWith('RESULT_') ? s.scene.at(-1) : 'final';
    const required =
      scope === 'final'
        ? '세 게임 순위를 모두 공개해 주세요.'
        : scope === '2'
          ? !s.progress.quizMethod ? '조별 순위를 공개하려면 선택 3 투표로 평균 또는 중앙값을 결정해 주세요.' :
            '퀴즈에서 마지막 정답을 공개하거나 조기 종료를 눌러 주세요.'
          : '해당 게임에서 한 라운드 이상 결과를 확정해 주세요.';
    return (
      scorePanel(s, scope) ||
      panel('순위 공개 대기', '<p>' + required + ' 운영 메뉴에서 원하는 단계로 이동할 수 있어요.</p>')
    );
  }
  return '';
}
