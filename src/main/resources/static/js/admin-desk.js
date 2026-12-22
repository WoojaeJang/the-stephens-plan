import { challengeClock, testInfo, timedChallenge } from './test-games.js';
import { currentDraw, esc, phases, practiceAverage, prizeLabel, scenes, teams } from './poll.js';
import { letter, optionText } from './quiz-options.js';
import { lockedStep, progressText, restartLabel, stepLabel } from './admin-navigation.js';

import { drawLabel, isRunning, finished, awarded, fixedEntries } from './draw-shared.js';
const gameNumber = { PLATFORM: 1, QUIZ: 2, SILENT_ORDER: 3 };
const election = (s) => s.phase === 'ELECTION' || s.phase === 'APPOINTED';
const scored = (s) => s.scene === 'QUIZ' || s.scene === 'PRACTICE';
const choice = (s) => s.scene.startsWith('VOTE_');
const preparing = (s) => ['SETUP', 'RULES'].includes(s.phase) && s.activeRoundNo == null;
const draw = (s) => s.scene.startsWith('DRAW_');
const pickingNumbers = (s) => s.challenge && currentDraw(s)?.testGame === 'UNIQUE';
export function showMode(s) {
  const dir = s.directory.split(/[\\/]/).pop().toLowerCase();
  if (dir === 'event') return { id: dir, label: '본행사' };
  if (dir === 'event-test') return { id: dir, label: '실전 테스트' };
  if (dir === 'rehearsal') return { id: dir, label: '리허설' };
  return { id: 'custom', label: '별도 행사' };
}
const names = {
  START_GAME: '게임 시작',
  START_ROUND: '주제 공개 · 입장 시작',
  OPEN_CHANCE: '정렬 완료 · 찬스 확인',
  END_GAME: '게임 종료 · 순위로',
};
const history = (s) => s.progress.completedScenes ?? [];

function roster(s) {
  const game = gameNumber[s.scene],
    fixed = game && !preparing(s);
  if (election(s))
    return s.participants
      .filter(({ person: p }) => p.attendance === 'CONFIRMED' && !p.archived && p.groupType === 'EXCHANGE' && teams.includes(p.exchangeTeamNo))
      .map(x => ({ ...x, person: { ...x.person, teamNo: x.person.exchangeTeamNo } }));
  const drawing = draw(s) && currentDraw(s);
  const members = new Map((s.progress.members[game] ?? []).map((m) => [m.id, m]));
  const published = ['REVEALED', 'TIED'].includes(s.phase) && s.progress.promptExclusions[s.scene];
  const excluded = new Set(drawing?.excluded ?? (published || s.progress.exclusions));
  if (drawing) {
    // A draw uses the frozen members, even if the main roster changes later.
    const people = new Map(s.participants.map((x) => [x.person.id, x]));
    return drawing.members.map((m) => {
      const row = people.get(m.id);
      return { ...row, person: { ...row?.person, ...m }, excluded: excluded.has(m.id) };
    });
  }
  return s.participants
    .filter(
      (x) =>
        (x.person.attendance === 'CONFIRMED' && !x.person.archived) ||
        x.submitted ||
        (fixed && members.has(x.person.id)),
    )
    .map((x) => {
      const m = members.get(x.person.id);
      const person = fixed && m ? { ...x.person, name: m.name, teamNo: m.teamNo } : x.person;
      return {
        ...x,
        person,
        excluded: game ? !m : excluded.has(person.id),
      };
    });
}
function counts(rows) {
  const included = rows.filter((x) => !x.excluded);
  const valid = included.filter((x) => x.submitted).length;
  return {
    total: rows.length,
    online: rows.filter((x) => x.online).length,
    eligible: included.length,
    excluded: rows.length - included.length,
    valid,
    pending: included.length - valid,
    staff: rows.filter((x) => x.person.staff).length,
  };
}
function stats(s, r) {
  const c = counts(r);
  let items;
  if (s.challenge) {
    const submitted = s.challenge.answered.length;
    const singles = s.challenge.singles.length;
    items = pickingNumbers(s) ? [
      ['참여 대상', c.eligible], ['선택 완료', submitted], ['미선택', c.eligible - submitted],
      ['단독 선택', singles], ['중복 선택', submitted - singles],
    ] : [
      ['전체 참가자', c.total], ['현재 제외', c.excluded], ['참여 대상', c.eligible],
      ['제출 완료', submitted], ['미제출', c.eligible - submitted],
    ];
  } else if (s.rps) {
    const game = s.rps;
    const open = game.phase === 'OPEN';
    items = [
      ['전체 참가자', c.total], ['현재 제외', c.excluded],
      ['라운드 참여', game.entered],
      [open ? '선택 완료' : '누적 탈락', open ? game.responded.length : c.eligible - (game.reserved ?? game.players).length],
      [open ? '미응답' : '현재 생존', open ? game.entered - game.responded.length : (game.reserved ?? game.players).length],
    ];
  } else if (draw(s)) {
    const previous = new Set(
      s.progress.draws
        .filter((d) => d.id !== currentDraw(s).id)
        .flatMap(awarded)
        .filter(Boolean),
    );
    items = [
      ['전체 참가자', c.total],
      ['이전 당첨자', previous.size],
      ['현재 제외', c.excluded],
      ['스태프 표시', c.staff],
      ['최종 추첨 대상', c.eligible],
    ];
  } else if (s.scene === 'PLATFORM' || s.scene === 'SILENT_ORDER') {
    const members = s.progress.members[gameNumber[s.scene]] ?? [];
    const cap = Math.min(...teams.map((t) => members.filter((m) => m.teamNo === t).length));
    const size =
      s.scene === 'SILENT_ORDER' &&
      s.order.find((r) => r.number === s.activeRoundNo)?.draft.lineup[1]?.length;
    items = [
      ['전체 참가자', c.total],
      ['스태프 표시', c.staff],
      ['현재 제외', c.excluded],
      ['참여 대상', c.eligible],
      size ? ['조별 출전 · 최대 ' + cap + '명', size] : ['조별 공통 상한', cap],
    ];
  } else if (s.scene === 'ATTENDANCE') {
    const { total, entered } = s.attendance;
    items = [
      ['전체 참가자', c.total], ['출석 대상', total], ['입장 완료', entered],
      ['미입장', total - entered], ['현재 제외', c.excluded],
    ];
  } else {
    const promptStage = (choice(s) && !election(s)) || s.scene === 'PRACTICE' || s.scene === 'QUIZ';
    items = [
      ['전체 참가자', c.total],
      ['현재 접속', c.online],
      promptStage ? ['유효 응답', c.valid] : ['미접속', c.total - c.online],
      promptStage ? ['미응답', c.pending] : ['참여 대상', c.eligible],
      ['현재 제외', c.excluded],
    ];
  }
  return items
    .map(([label, n]) => '<div class="metric"><span>' + label + '</span><strong>' + n + '명</strong></div>')
    .join('');
}
function choiceOptions(s) {
  if (s.prompt) return s.prompt.content.options;
  if (s.scene === 'VOTE_3') return s.config.aggregationVote;
  return (s.scene === 'VOTE_1' ? ['평등', '경쟁'] : ['장전된 총', '러시안 룰렛']).map((label, i) => ({
    id: i ? 'B' : 'A',
    label,
  }));
}
function stage(s) {
  const p = s.progress,
    reviewing = p.reviewing;
  if (reviewing != null) {
    const old = history(s)[reviewing];
    return [
      '빔 다시보기 · ' + stepLabel(old.scene),
      old.scene.startsWith('RESULT_') ? phases[old.phase] : scenes[old.scene],
      '현재 진행 · ' + scenes[s.scene] + ' / ' + phases[s.phase],
    ];
  }
  if (s.scene === 'CHOICE_4')
    return ['CHOICE 04 · 조별 찬스', '권한 vs 소통', Object.keys(p.chances).length === 4 ? '네 조 저장 완료' : '조별 선택 대기'];
  if (election(s))
    return ['CHOICE 02 · 교류조 선출', s.phase === 'APPOINTED' ? '조장·부조장 발표' :
      s.prompt.result.winner === 'A' ? '부조장을 뽑아 주세요' : '조장을 뽑아 주세요', '참석 확정 교류조만 표시'];
  if (choice(s) && s.phase === 'READY')
    return ['CHOICE 0' + s.scene.at(-1) + ' · 인원 확인', '투표 인원 확인', '인원 확정 전'];
  if (choice(s))
    return [
      s.scene === 'VOTE_3' ? 'CHOICE 03 · 다음 퀴즈의 조별 점수 산정 방식' : 'CHOICE 0' + s.scene.at(-1) + ' · 선택 투표',
      choiceOptions(s)
        .map((o) => o.label)
        .join(' vs '),
      {
        VOTERS_CONFIRMED: '인원 확정 · 투표 대기',
        OPEN: '투표 진행 중',
        CLOSED: '투표 마감 · 공개 대기',
        TIED: '동수 · 재투표 대기',
        REVEALED: '선택 결과 공개',
      }[s.phase] + (s.prompt?.attempt > 1 ? ' / ' + s.prompt.attempt + '차 투표' : ''),
    ];
  if (s.scene === 'LOBBY') return ['OPENING', "THE STEPHEN'S PLAN", '참가자 입장 대기'];
  if (s.scene === 'ATTENDANCE') {
    const { first, total, entered } = s.attendance;
    return ['CHECK-IN', first.length ? first.map(t => t + '조').join(' · ') + ' 전원 입장 1위' : '출석체크',
      '입장 완료　' + entered + ' / ' + total + '명'];
  }
  if (s.scene === 'PRACTICE')
    return ['PRACTICE · 테스트 퀴즈', s.prompt?.content.text ?? s.config.practice.text, phases[s.phase]];
  if (gameNumber[s.scene]) {
    const label = 'GAME 0' + gameNumber[s.scene] + (s.scene === 'QUIZ' && s.prompt ? ' · ' + scenes.QUIZ : '');
    const rounds = s.scene === 'PLATFORM' ? s.platform : s.order;
    const suffix = s.activeRoundNo ? '　' + s.activeRoundNo + ' / ' + rounds.length + ' 라운드' : '';
    const order = s.scene === 'SILENT_ORDER' && s.phase === 'ALIGNING' &&
      s.order.find(r => r.number === s.activeRoundNo)?.draft;
    const size = order?.lineup?.[1]?.length;
    return [
      label,
      s.scene === 'QUIZ' && s.prompt
        ? s.progress.quizNumber + '번 · ' + s.prompt.content.text
        : scenes[s.scene] + suffix,
      order?.turn ? (order.turn === size ? '대표 입장' : order.turn + '번째 입장') +
        '　·　' + order.turn + ' / ' + size : phases[s.phase],
    ];
  }
  if (draw(s)) {
    const d = currentDraw(s);
    if (d.series) {
      const p = d.series;
      const label = d.slot === 2 ? '미니게임 천국' : d.slot === 4 ? '무대 대결' : d.slot === 5 ? '최종 레이스' : '장기자랑';
      const status = { RESULT:'이번 종목 TOP 10', TOTAL:'누적 TOP 10', THIRD:'종합 3위', SECOND:'종합 2위',
        TIE:'공동 1위 · 특별 추첨', FIRST:'우승자 발표', FINAL_TABLE:'최종 TOP 10', QUALIFIED:'예선 통과',
        STAGE:'무대 진출 3명', DONE:'시상 완료' }[p.step];
      return [drawLabel(d) + '　·　' + label,
        status || (p.kind ? testInfo(d).name : '마블 룰렛 ① → ② → ③ → ④'),
        d.slot === 2 ? '종목 ' + Math.min(6, p.rounds.length + (p.step === 'READY' ? 1 : 0)) + ' / 6　·　개인전 600점'
          : finished(d) ? '당첨자 저장 완료' : '예선 탈락은 이번 회차에만 적용됩니다.'];
    }
    if (s.challenge && isRunning(d)) {
      const g = s.challenge;
      const status = g.phase === 'OPEN' ? '남은 시간 ' + challengeClock(g.remainingMs) :
        g.phase === 'READY' ? '시작 준비' : g.phase === 'REVEAL' ? '마감 · 결과 공개' : '결과 확정 중';
      return [testInfo(d).title + '　·　TEST', testInfo(d).name, g.round + '라운드 · ' + status];
    }
    if (s.rps) {
      const game = s.rps;
      const phase = game.phase === 'HOST' ? '스테파노 선택 대기' :
        game.round + '라운드 · ' + (game.phase === 'OPEN' ? '참가자 선택 중' : game.replay ? '재대결' : '결과 공개');
      return [testInfo(d).title + '　·　TEST', testInfo(d).name, phase];
    }
    if (s.progress.collapseTest)
      return [testInfo(d).title + '　·　TEST', testInfo(d).name, finished(d) ? '테스트 완료' : isRunning(d) ? '진행 중' : '테스트 준비'];
    const label = d.bonusNo ? '추가 경품' : '행운의 시간';
    const title = d.bonusNo
      ? '추가 경품 추첨 · ' + d.bonusNo + '회'
      : `${prizeLabel(d.slot)} / 6　·　게임 ${d.game} 뒤`;
    return [
      drawLabel(d) + ' · ' + label,
      title,
      d.winner ? '당첨자 확정' : isRunning(d) ? '추첨 진행 중' : '제외는 해제할 때까지 투표 집계·게임·추첨에 적용됩니다.',
    ];
  }
  return [
    s.scene === 'FINAL' || s.scene === 'END' ? 'FINAL' : 'RESULT 0' + s.scene.at(-1),
    scenes[s.scene],
    phases[s.phase],
  ];
}
function banner(s) {
  const [tag, title, status] = stage(s);
  return (
    '<div><span>' +
    esc(tag) +
    '</span><h2>' +
    esc(title) +
    '</h2></div><p><span class="step-position">' +
    (s.origin ? '복귀 · ' + scenes[s.origin.scene] + '　' : '') +
    progressText(s.origin ?? s, !s.activeRoundNo) +
    '</span>' +
    esc(status) +
    '</p>'
  );
}
function response(s, x) {
  if (election(s)) {
    const acting = x.person.actingLeader;
    if (!acting && s.progress.appointees[x.person.teamNo] !== x.person.id) return '후보';
    return acting === (s.prompt.result.winner === 'A') ? '조장' : '부조장';
  }
  if (draw(s)) {
    const d = currentDraw(s);
    if (d.series && !isRunning(d)) {
      if (awarded(d).includes(x.person.id)) return '<b class="won">당첨</b>';
      if (d.series.finalists.includes(x.person.id)) return '<b class="correct">진출</b>';
      const total = d.series.totals.find(t => t.id === x.person.id);
      if (total) return '<b class="won">' + total.points + '점</b>';
      if (d.slot === 2 && d.series.rounds.length && !x.excluded) return '<span class="muted">0점</span>';
      if (d.series.qualified.includes(x.person.id)) return '<span class="correct">통과</span>';
    }
    if (pickingNumbers(s)) {
      const n = s.challenge.choices[x.person.id];
      if (n == null) return '<span class="muted">' + (x.excluded ? '—' : '미선택') + '</span>';
      return '<b class="' + (s.challenge.singles.includes(n) ? 'correct' : 'incorrect') + '">' + n + '번</b>';
    }
    if (s.challenge) {
      if (x.excluded) return '—';
      if (currentDraw(s).survivors.includes(x.person.id)) return '<b class="won">당첨</b>';
      return s.challenge.answered.includes(x.person.id) ? '<span class="correct">완료</span>' : '<span class="muted">미제출</span>';
    }
    if (currentDraw(s)?.testGame === 'RPS') {
      if (x.excluded) return '—';
      const g = s.rps;
      if (!g) return currentDraw(s).survivors.includes(x.person.id) ? '<span class="won">당첨</span>' : '—';
      if (!g.players.includes(x.person.id)) return '<span class="muted">탈락</span>';
      if (g.reserved) return g.reserved.includes(x.person.id) ? '<span class="correct">생존</span>' : '후보';
      if (g.phase === 'OPEN') return g.responded.includes(x.person.id) ? '<span class="correct">완료</span>' : '대기';
      return g.phase === 'HOST' ? '참여' : g.replay ? '재대결' : '<span class="correct">생존</span>';
    }
    const index = s.progress.draws.findLastIndex((d) => awarded(d).includes(x.person.id));
    return index < 0
      ? '<span class="muted">—</span>'
      : '<span class="won" title="' + drawLabel(s.progress.draws[index]) + ' 당첨">★</span>';
  }
  if (s.scene === 'ATTENDANCE')
    return x.excluded || !x.person.teamNo ? '—' : x.person.firstLoginAt != null
      ? '<span class="correct">입장</span>' : !x.person.phone
        ? '<span class="incorrect" title="이름을 눌러 전화번호를 등록하세요">번호 없음</span>'
        : '<span class="muted">대기</span>';
  if (!choice(s) && !['QUIZ', 'PRACTICE'].includes(s.scene))
    return '<span class="muted">' + (x.excluded ? '제외' : '대상') + '</span>';
  const id = x.answer?.optionId;
  if (!id) return '<span class="muted">' + (x.excluded ? '—' : '대기') + '</span>';
  const options = s.prompt?.content.options ?? [],
    i = options.findIndex((o) => o.id === id);
  const label = options[i]?.label ?? id;
  if (choice(s))
    return (
      '<span class="answer-' +
      (i === 0 ? 'a' : 'b') +
      '" title="' +
      esc(label) +
      '">' +
      esc(label) +
      '</span>'
    );
  const correct = s.prompt.result && id === s.prompt.result.correctId;
  return (
    '<span class="' +
    (s.prompt.result ? (correct ? 'correct' : 'incorrect') : '') +
    '" title="' +
    esc(label) +
    '">' +
    (s.scene === 'QUIZ' && options.length === 4 ? letter(i) : esc(label)) +
    '</span>'
  );
}
function numberStatus(s, id) {
  const n = s.challenge.choices[id];
  if (n == null) return '—';
  if (currentDraw(s).survivors.includes(id)) return '<b class="won">당첨</b>';
  return s.challenge.singles.includes(n) ? '<span class="correct">단독</span>' : '<span class="incorrect">중복</span>';
}
function row(s, x) {
  const p = x.person,
    isDraw = draw(s),
    game = gameNumber[s.scene];
  const canEdit = ['LOBBY', 'ATTENDANCE'].includes(s.scene) ||
    ((choice(s) || s.scene === 'PRACTICE') && ['READY', 'OPEN', 'CLOSED'].includes(s.phase));
  const canPick = game && preparing(s) && p.teamNo;
  const canDraw =
    isDraw &&
    !isRunning(currentDraw(s)) &&
    !finished(currentDraw(s)) &&
    !fixedEntries(currentDraw(s)) &&
    currentDraw(s).members.some((m) => m.id === p.id);
  const cmd = canDraw ? 'draw-exclude' : canEdit || canPick ? 'exclude' : '';
  const assigned = s.progress.appointees[p.teamNo] === p.id;
  const checkbox = pickingNumbers(s) && !x.excluded ? numberStatus(s, p.id) : election(s)
    ? p.actingLeader ? '<span class="muted">임시</span>' : s.phase === 'APPOINTED' ? (assigned ? '✓' : '—')
      : `<input type="radio" name="officer-${p.teamNo}" data-cmd="appoint" data-team="${p.teamNo}"
          data-id="${p.id}" aria-label="${p.teamNo}조 ${esc(p.name)} 임명" ${assigned ? 'checked' : ''}>`
    : cmd
    ? '<input type="checkbox" data-cmd="' +
      cmd +
      '" data-id="' +
      p.id +
      '" aria-label="' +
      esc(p.name) +
      ' 제외" title="체크를 풀 때까지 투표 집계·게임·추첨에서 제외"' +
      (x.excluded ? ' checked' : '') +
      '>'
    : '<span class="muted" title="' +
      (game === 2 ? '퀴즈 시작 시 확정한 명단' : '현재 단계에서 확정된 상태') +
      '">' +
      (x.excluded ? '제외' : '—') +
      '</span>';
  return (
    '<tr' +
    (x.excluded ? ' class="excluded"' : '') +
    '><td><button class="person-link" data-cmd="person" data-id="' +
    p.id +
    '" title="' +
    esc(p.name) +
    '">' +
    esc(p.name) +
    '</button>' +
    (p.staff ? ' <span class="staff" title="스태프">S</span>' : '') +
    '</td><td><span class="online-dot ' +
    (x.online ? 'on' : 'off') +
    '" role="img" aria-label="' +
    (x.online ? '접속' : '미접속') +
    '" title="' +
    (x.online ? '접속' : '미접속') +
    '"></span></td><td>' +
    response(s, x) +
    '</td>' +
    (scored(s) ? '<td>' + (x.questionPoints ?? '—') + '</td>' : '') +
    '<td>' +
    checkbox +
    '</td></tr>'
  );
}
function teamsBoard(s, rows) {
  const label = pickingNumbers(s) ? '선택 숫자' : election(s) ? '역할' : s.challenge || currentDraw(s)?.testGame === 'RPS' ? '상태' : draw(s)
    ? currentDraw(s)?.series ? '현황' : '당첨'
    : choice(s)
      ? '응답'
      : s.scene === 'QUIZ' || s.scene === 'PRACTICE'
        ? '답변'
        : s.scene === 'ATTENDANCE' ? '출석' : '참여';
  const group = (t, m) =>
    '<article class="roster-team"><header><h3>' +
    t +
    '</h3><span>' +
    (s.scene === 'ATTENDANCE' && t !== '미배정'
      ? m.filter(x => !x.excluded && x.person.firstLoginAt != null).length + ' / ' + counts(m).eligible
      : (m.some(x => x.excluded) ? counts(m).eligible + ' / ' : '') + m.length) +
    '명</span></header><div class="team-scroll"><table class="roster-table' +
    (scored(s) ? ' quiz-table' : '') +
    '"><thead><tr><th scope="col">이름</th><th scope="col">접속</th><th scope="col">' +
    label +
    '</th>' +
    (scored(s) ? '<th scope="col">점수</th>' : '') +
    '<th scope="col">' + (pickingNumbers(s) ? '판정' : election(s) ? '임명' : '제외') + '</th></tr></thead><tbody>' +
    m.map((x) => row(s, x)).join('') +
    '</tbody></table></div></article>';
  const missing = rows.filter((x) => !x.person.teamNo);
  return (
    '<div class="team-board">' +
    teams
      .map((t) =>
        group(
          t + '조',
          rows.filter((x) => x.person.teamNo === t),
        ),
      )
      .join('') +
    '</div>' +
    (missing.length
      ? '<details class="unassigned"><summary>미배정 ' +
        missing.length +
        '명</summary>' +
        group('미배정', missing) +
        '</details>'
      : '')
  );
}
function summary(s, rows) {
  const c = counts(rows);
  let headline = '',
    note = '';
  if (s.progress.reviewing != null) {
    headline = '빔만 이전 화면을 보여 주고 있습니다. 휴대폰은 현재 단계를 유지합니다.';
    note = '현재 진행으로 돌아가거나, 상단에서 원하는 단계를 눌러 이동 또는 재시작하세요.';
  } else if (election(s)) {
    const done = s.phase === 'APPOINTED';
    headline = done ? '네 조의 조장과 부조장을 공개했습니다.' :
      '조별로 새로 뽑은 한 명을 선택하세요　·　' + Object.keys(s.progress.appointees).length + ' / 4조';
    note = done ? '잘못 지정한 경우 임명 수정을 눌러 주세요.' :
      '선택한 이름은 자동 저장됩니다. 네 조를 모두 선택한 뒤 빔에 함께 발표하세요.';
  } else if (choice(s)) {
    const res = s.prompt?.result,
      tally =
        res &&
        choiceOptions(s)
          .map((o) => o.label + ' ' + res.counts[o.id] + '표')
          .join(' · ');
    headline =
      '집계 대상 ' +
      c.eligible +
      '명　/　' +
      (s.phase === 'TIED'
        ? '동수 · 재투표'
        : s.phase === 'REVEALED'
          ? '선택 결과 공개'
          : '선택 결과 공개 전');
    if (res) headline += '　·　' + tally;
    const hint = {
      READY: '집계할 인원을 확인하고 인원 확정을 눌러 주세요. 빔과 휴대폰은 대기 중입니다.',
      VOTERS_CONFIRMED: '투표 시작을 누르면 빔과 휴대폰에 선택지가 열립니다.',
      OPEN: c.valid
        ? '집계할 표가 들어왔습니다. 투표를 마감할 수 있습니다.'
        : '참가자 화면에서 첫 표를 받으면 투표를 마감할 수 있습니다.',
      CLOSED: '결과 공개를 눌러 빔에 득표수를 표시하세요.',
      TIED: '재투표를 시작하면 같은 두 선택지로 다시 투표합니다.',
      REVEALED:
        '‘다시 투표’를 누르면 인원 확인으로 돌아갑니다. 다음 화면은 ' +
        { VOTE_1: '선택 2', VOTE_2: '교류조 선출 안내', VOTE_3: scenes.QUIZ }[s.scene] + '입니다.',
    };
    note = hint[s.phase];
    if (s.scene === 'VOTE_1' && res?.winner === 'B' && s.progress.practice.length && !s.progress.published[1])
      note = '연습 평균　' + s.progress.practice.map(t => t.teamNo + '조 ' + practiceAverage(t)).join('　·　')
        + '　/　동점은 첫 정답순, 이후 추첨 순서';
    if (s.phase === 'READY' || s.phase === 'OPEN')
      note +=
        ' <a href="/play" target="_blank" rel="noopener">참가자 화면 열기 ↗</a>' +
        (showMode(s).id === 'rehearsal' ? ' <small>리허설 번호 010-0000-0001</small>' : '');
    note += '<span class="legend">S = 스태프 · 전원 투표 가능 · 제외한 표는 집계에서 빠지며 다음 단계도 제외됩니다.</span>';
  } else if (s.scene === 'PRACTICE' || (s.scene === 'QUIZ' && !preparing(s))) {
    const opts = s.prompt?.content.options ?? [],
      res = s.prompt?.result;
    headline =
      (s.scene === 'QUIZ'
        ? '본게임 ' + s.progress.quizNumber + ' / ' + s.config.quizItems.length + '문항'
        : '연습 OX') +
      '　/　제출 ' +
      c.valid +
      '명';
    if (opts.length) headline += '　·　' + opts.map((_, i) => optionText(opts, i)).join('　/　');
    if (res) {
      note = '정답 ' + esc(optionText(opts, opts.findIndex((o) => o.id === res.correctId)));
      if (s.scene === 'PRACTICE') note += '　·　개인 경품 1위 ' + esc(res.fastestName ?? '없음');
      if (s.phase === 'CLOSED') note += '　·　정답 공개를 눌러 빔에 표시하세요.';
    } else {
      note =
        s.phase === 'OPEN'
          ? '참가자 휴대폰에서 응답을 받고 있습니다.'
          : '문항 시작을 누르면 빔에 문제와 보기가, 휴대폰에는 보기만 표시됩니다.';
    }
    if (s.scene === 'PRACTICE' && s.phase === 'REVEALED') {
      const p = s.progress;
      headline = '조별 평균　' + p.practice.map(t => t.teamNo + '조 ' + practiceAverage(t)
        + (t.bonus ? ' (+' + t.bonus + ')' : '')).join('　·　');
      note += p.practiceAwards.length ? '　·　조별 점수 자동 지급 완료. 정정은 지급 내역에서 할 수 있습니다.'
        : p.practice.some(t => t.bonus) ? '　·　자동 지급 전의 연습 기록입니다.' : '　·　조별 지급 대상 없음';
    } else if (s.phase === 'REVEALED' && !lockedStep(s, s.scene))
      note += '　·　새 응답을 받으려면 ‘' + restartLabel(s.scene) + '’을 누르세요.';
  } else if (s.scene === 'ATTENDANCE') {
    headline = s.attendance.teams.map(t => t.teamNo + '조　' + t.entered + ' / ' + t.members.length + '명').join('　　');
    const missing = rows.filter(x => !x.excluded && x.person.teamNo && !x.person.phone && !x.person.firstLoginAt).length;
    note = (missing ? '전화번호 미등록 ' + missing + '명　·　이름을 눌러 번호를 등록하세요. ' : '최초 입장 기준입니다. 제외한 사람은 출석 대상에서 빠집니다. ') +
      (s.attendance.first.length ? '상단에서 1위 조의 점수 카드를 눌러 보너스를 지급하세요.' : '가장 먼저 전원 입장한 조를 표시합니다.');
  } else if (s.scene === 'LOBBY') {
    headline = '참가자 입장　/　접속 ' + c.online + '명　·　참여 대상 ' + c.eligible + '명';
    note =
      '제외를 체크하면 해제할 때까지 연습·투표 집계·게임·추첨에서 빠집니다. <a href="/display" target="_blank" rel="noopener">빔 화면 열기 ↗</a>';
  } else return '';
  return '<div class="summary-panel"><h3>' + esc(headline) + '</h3><p>' + note + '</p></div>';
}
function transport(s) {
  const allowed = s.allowedActions,
    h = history(s),
    ix = s.progress.reviewing,
    reviewing = ix != null;
  const control = (label, action, enabled, main = false, attrs = '') =>
    '<button type="button" ' +
    action +
    ' ' +
    attrs +
    ' class="' +
    (main ? 'next' : '') +
    '"' +
    (enabled ? '' : ' disabled') +
    '>' +
    esc(label) +
    '</button>';
  const flow = (a, label, main = false) =>
    control(label, 'data-cmd="flow" data-action="' + a + '"', allowed.includes(a) && !reviewing, main);
  const prevIx = reviewing ? ix - 1 : h.length - 1;
  let buttons = [
    control(
      prevIx >= 0 ? '이전 빔 · ' + (h[prevIx].scene.startsWith('RESULT_') ? phases[h[prevIx].phase] : stepLabel(h[prevIx].scene)) : '이전 빔 화면',
      'data-cmd="review"',
      prevIx >= 0 && !isRunning(currentDraw(s)),
      false,
      'data-index="' + prevIx + '"',
    ),
    control(s.joinUrl ? (s.qrLarge ? 'QR 축소' : 'QR 확대') : '휴대폰 연결 · QR 설정', 'data-cmd="qr"', true),
  ];
  if (!reviewing && draw(s)) {
    const d = currentDraw(s);
    const test = !!s.progress.collapseTest;
    const running = isRunning(d);
    const count = d.members.length - d.excluded.length;
    if (test || d.bonusNo) buttons.shift();
    buttons.push(control('추첨 기록', 'data-tab="winners"', true));
    if (running) {
      if (d.testGame !== 'RPS')
        buttons.push(control('결과 다시 저장', 'data-cmd="draw-retry"', true, false, 'hidden'));
      buttons.push(control(test ? '테스트 중단' : '추첨 중단', 'data-cmd="draw-abort"', true));
      if (d.testGame === 'TAIL')
        buttons.push(control('게임 종료 · 당첨 확정', 'data-cmd="draw-tail-finish"', false, true));
      if (timedChallenge(d.testGame))
        buttons.push(control(d.series ? '이 종목 마감' : '게임 종료 · 당첨 확정', 'data-cmd="draw-challenge-finish"', s.challenge?.phase === 'OPEN', true));
      if (d.testGame === 'RPS')
        buttons.push(control(s.rps?.reserved ? '빈자리 추첨 · 3명 확정' : d.series ? '예선 통과자 확정' : '게임 종료 · 당첨 확정', 'data-cmd="draw-rps-finish"',
          s.rps?.phase === 'REVEAL' && (!!s.rps.reserved || !s.rps.replay && (!d.series || s.rps.qualified)), true));
    } else {
      if (test || d.bonusNo)
        buttons.push(
          control(
            finished(d) ? '기존 진행으로 돌아가기' : '취소하고 돌아가기',
            'data-cmd="bonus-return"',
            true,
            finished(d),
          ),
        );
      const step = d.series?.step;
      if (step === 'FIRST' || step === 'FINAL_TABLE')
        buttons.push(control(step === 'FIRST' ? '최종 TOP 10' : '시상대 보기',
          'data-cmd="draw-series" data-action="' + (step === 'FIRST' ? 'TABLE' : 'PODIUM') + '"', true));
      if (step && !finished(d) && step !== 'READY') {
        const action = step === 'TIE' ? 'SPECIAL_DRAW' : step === 'STAGE' ? 'AWARD' : 'NEXT';
        const text = {RESULT: d.series.rounds.length === 6 ? '시상대 공개' : '개인 종합 순위', TOTAL:'다음 종목 소개',
          THIRD:'다음 순위 공개', SECOND:'1위 공개', TIE:'공동 1위 특별 추첨',
          QUALIFIED: count === 3 && d.slot !== 5 ? '무대 진출자 발표' : d.slot === 4 ? '붕괴의 순간 준비' : d.slot === 5 ? '전체 코스 준비' : '왕관 쟁탈전 준비',
          STAGE: d.slot === 4 ? '승자 저장 · 공개' : '세 명 시상 확정'}[step];
        buttons.push(control(text, 'data-cmd="draw-series" data-action="' + action + '"', true, true));
      } else if (step === 'READY' && [4,6].includes(d.slot) && count <= 3) {
        buttons.push(control(count === 3 ? '세 명 무대 진출' : '무대 출전자 3명 필요', 'data-cmd="draw-series" data-action="FINALISTS"', count === 3, true));
      } else if (!finished(d))
        buttons.push(
          control(
            test ? '테스트 시작 · ' + count + '명' : d.series?.kind ? testInfo(d).name + ' 시작' : count === 1 ? '1명 단독 당첨' : '추첨 시작 · ' + count + '명',
            'data-cmd="draw-start"',
            false,
            true,
          ),
        );
      else if (test) buttons.push(control('한 번 더 테스트', 'data-cmd="bonus-retest"', true));
      else if (d.bonusNo) buttons.push(control('한 번 더 추첨', 'data-cmd="bonus-again"', true));
      else if (allowed.includes('NEXT')) buttons.push(flow('NEXT', '다음 화면', true));
      else buttons.push(control(prizeLabel(d.slot + 1) + (d.slot === 5 ? '으로 이동' : '로 이동'), 'data-cmd="new-draw"', true, true));
    }
  } else if (reviewing) {
    const old = h[ix];
    buttons.push(
      control(
        stepLabel(old.scene) + ' 이동 · 초기화',
        'data-cmd="open-step" data-step="' + old.scene + '"',
        true,
      ),
    );
    if (ix + 1 < h.length)
      buttons.push(
        control(
          '다음 빔 · ' + stepLabel(h[ix + 1].scene),
          'data-cmd="review"',
          true,
          false,
          'data-index="' + (ix + 1) + '"',
        ),
      );
    buttons.push(control('현재 진행으로', 'data-cmd="review"', true, true, 'data-index="live"'));
  } else if (s.scene === 'LOBBY' || s.scene === 'ATTENDANCE') {
    buttons.push(flow('NEXT', s.scene === 'LOBBY' ? '출석체크로' : '연습 문제로', true));
  } else if (preparing(s) && gameNumber[s.scene]) {
    if (s.phase === 'SETUP') buttons.push(flow('SHOW_RULES', '게임 설명 보기', true));
    else buttons.push(flow('START_GAME', '게임 시작', true));
  } else if (s.scene === 'CHOICE_4') {
    buttons.push(flow('NEXT', '게임 3으로', true));
  } else if (s.phase === 'ELECTION') {
    buttons.push(flow('NEXT', '조장·부조장 발표', true));
  } else if (s.phase === 'APPOINTED') {
    buttons.push(flow('EDIT_OFFICERS', '임명 수정'), flow('NEXT', '게임 1으로', true));
  } else if (s.scene.startsWith('RESULT_') && allowed.includes('NEXT')) {
    const game = Number(s.scene.at(-1));
    const showTable = game < 3 && s.phase === 'PUBLISHED';
    const draw = prizeLabel(2 * game - 1) + (game === 2 ? '으로 이동' : '로 이동');
    buttons.push(flow('NEXT', showTable ? '누적 점수표 공개' : draw, true));
  } else if (allowed.includes('SHOW_INDIVIDUAL')) {
    buttons.push(flow('SHOW_INDIVIDUAL', '개인 순위 공개', true));
  } else if (choice(s) || s.scene === 'PRACTICE' || (s.scene === 'QUIZ' && !preparing(s))) {
    const v = choice(s);
    if (v && s.phase === 'READY') {
      buttons.push(flow('CONFIRM_VOTERS', '인원 확정', true));
      return buttons.join('');
    }
    if (v && s.phase === 'VOTERS_CONFIRMED') {
      buttons.push(flow('RECHECK_VOTERS', '인원 다시 확인'), flow('OPEN_PROMPT', '투표 시작', true));
      return buttons.join('');
    }
    const startButton = () => {
      if (s.phase === 'TIED') return flow('REVOTE', '재투표 시작');
      if (lockedStep(s, s.scene)) return control('퀴즈 점수 잠금', '', false);
      if (s.prompt) return control(restartLabel(s.scene), 'data-cmd="restart-current"', true);
      return flow('OPEN_PROMPT', v ? '투표 시작' : '문항 시작');
    };
    if (s.scene === 'QUIZ' && s.prompt) {
      const n = s.progress.quizNumber;
      const early = n < s.config.quizItems.length && !lockedStep(s, s.scene);
      buttons.push(startButton());
      if (s.phase === 'OPEN') buttons.push(flow('CLOSE_PROMPT', '문항 마감', true));
      if (s.phase === 'CLOSED') buttons.push(flow('REVEAL', '정답 공개', true));
      if (allowed.includes('END_GAME') && (early || s.phase === 'REVEALED'))
        buttons.push(flow('END_GAME', early ? '조기 종료 · ' + n + '번까지' : '개인 순위 공개', !early));
      if (s.phase === 'REVEALED' && allowed.includes('OPEN_PROMPT'))
        buttons.push(flow('OPEN_PROMPT', '다음 문항', true));
      return buttons.join('');
    }
    buttons.push(
      startButton(),
      ...(s.scene === 'PRACTICE' && s.phase === 'REVEALED' ? [] :
        [flow('CLOSE_PROMPT', v ? '투표 마감' : '문항 마감'), flow('REVEAL', v ? '결과 공개' : '정답 공개')]),
      flow('NEXT', s.scene === 'VOTE_2' && s.phase === 'REVEALED' ? '교류조 선출 안내' : '다음 화면', true),
    );
  } else if (s.activeRoundNo && ['PLATFORM', 'SILENT_ORDER'].includes(s.scene)) {
    const n = s.activeRoundNo;
    const rounds = s.scene === 'PLATFORM' ? s.platform : s.order;
    const draft = rounds[n - 1].draft;
    if (allowed.includes('SKIP_ROUND')) buttons.push(flow('SKIP_ROUND', n + '라운드 생략'));
    const early = rounds.some(r => r.number > n && r.status !== 'SKIPPED' ||
      !['SKIPPED','RESULTS_SHOWN','FINAL'].includes(r.status));
    if (allowed.includes('END_GAME') || early)
      buttons.push(flow('END_GAME', early ? '게임 ' + gameNumber[s.scene] + ' 조기 종료' : '게임 마치기 · 순위로', !early));
    if (allowed.includes('NEXT_ENTRANT')) {
      const next = draft.turn + 1;
      buttons.push(flow('NEXT_ENTRANT', next === draft.lineup[1].length ? '대표 입장' : '다음 참가자 · ' + next + '번째', true));
    }
    for (const action of ['START_ROUND', 'OPEN_CHANCE', 'REVEAL', 'NEXT']) {
      if (allowed.includes(action))
        buttons.push(flow(action, { REVEAL: '네 조 정답 공개', NEXT: '다음 라운드' }[action] ?? names[action], true));
    }
  } else {
    for (const a of allowed.filter(a => !['NEXT', 'START_TIMER', 'STOP_TIMER'].includes(a))) {
      buttons.push(flow(a, names[a] ?? a));
    }
    buttons.push(flow('NEXT', s.activeRoundNo ? '다음 라운드' : '다음 화면', true));
  }
  return buttons.join('');
}
export function deskView(s) {
  // The progress strip and stored scene keep their location while the desk shows a draw.
  if (s.progress.activeBonusId != null)
    s = { ...s, origin: s, scene: 'DRAW_BONUS', phase: 'DRAW', progress: { ...s.progress, reviewing: null } };
  const r = roster(s);
  return {
    metrics: stats(s, r),
    banner: banner(s),
    board: s.progress.reviewing == null && s.scene !== 'CHOICE_4' ? teamsBoard(s, r) : '',
    summary: draw(s) && s.progress.reviewing == null ? '' : summary(s, r),
    transport: transport(s),
  };
}
