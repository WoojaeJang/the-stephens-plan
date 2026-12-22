import { esc, scenes, phases } from './poll.js';

const steps = Object.keys(scenes);
const shortNames = {
  LOBBY: '입장',
  ATTENDANCE: '출석',
  PRACTICE: '연습',
  VOTE_1: '선택 1',
  VOTE_2: '선택 2',
  PLATFORM: '게임 1',
  RESULT_1: '결과 1',
  VOTE_3: '선택 3',
  QUIZ: '게임 2',
  RESULT_2: '결과 2',
  CHOICE_4: '선택 4',
  SILENT_ORDER: '게임 3',
  RESULT_3: '결과 3',
  FINAL: '시상',
  END: '종료',
};
const games = { PLATFORM: 1, QUIZ: 2, SILENT_ORDER: 3 };
export const stepLabel = (key) => shortNames[key] ?? scenes[key];
export const lockedStep = (s, key) => s.quizLockedAt != null && key === 'QUIZ';
export const restartLabel = (key) => {
  if (key === 'PRACTICE') return '연습 다시 시작';
  if (key.startsWith('VOTE_')) return '다시 투표';
  return key === 'QUIZ' ? '문항 다시 시작' : '라운드 다시 시작';
};
const stepNo = (key) => String(steps.indexOf(key) + 1).padStart(2, '0');
const name = (key) => games[key] ? '게임 ' + games[key] + ' · ' + scenes[key] : scenes[key];

function rounds(s, key) {
  if (key === 'PLATFORM') return s.platform;
  if (key === 'SILENT_ORDER') return s.order;
  return [];
}
function position(s, key) {
  if (key === 'QUIZ') return s.progress.quizNumber || 1;
  if (s.scene === key && s.activeRoundNo) return s.activeRoundNo;
  return (
    s.progress.roundNumbers?.[games[key]] ??
    rounds(s, key).findLast((r) => r.confirmed || r.draft.lineup[1])?.number ??
    1
  );
}
function total(s, key) {
  if (key === 'QUIZ') return s.config.quizItems.length;
  if (!games[key]) return 0;
  return rounds(s, key).length || (key === 'PLATFORM' ? s.config.platformUnits : s.config.orderRounds).length;
}
export function progressText(s, includeRound = true) {
  const suffix = includeRound && games[s.scene]
    ? ' · ' + position(s, s.scene) + ' / ' + total(s, s.scene) + (s.scene === 'QUIZ' ? ' 문항' : ' 라운드')
    : '';
  return stepNo(s.scene) + ' / ' + steps.length + ' 단계' + suffix;
}
export function progressStrip(s) {
  return steps
    .map(
      (key) =>
        '<li><button type="button" data-cmd="open-step" data-step="' +
        key +
        '" title="' +
        esc(stepNo(key) + ' · ' + name(key) + ' 이동 및 초기화 메뉴 열기') +
        '"' +
        (key === s.scene ? ' aria-current="step"' : '') +
        '>' +
        stepLabel(key) +
        '</button></li>',
    )
    .join('');
}

export function navigationPanel(s, selected) {
  const current = s.scene;
  const grid = steps
    .map(
      (key) =>
        '<button type="button" data-cmd="pick-step" data-step="' +
        key +
        '" aria-pressed="' +
        (key === selected) +
        '"' +
        (key === current ? ' aria-current="step"' : '') +
        '>' +
        '<span>' +
        stepNo(key) +
        (key === current ? ' · 현재' : '') +
        '</span>' +
        esc(name(key)) +
        '</button>',
    )
    .join('');
  const quiz = selected === 'QUIZ';
  const vote = selected.startsWith('VOTE_');
  const count = total(s, selected);
  const target = position(s, selected);
  const label = quiz ? '문항' : '라운드';
  const numbers = Array.from({ length: count }, (_, i) => {
    const n = i + 1;
    const status = quiz
      ? s.quiz.find((q) => q.key === s.config.quizItems[i].key)?.status
      : rounds(s, selected)[i]?.status;
    return (
      '<option value="' +
      n +
      '"' +
      (target === n ? ' selected' : '') +
      '>' +
      n +
      (quiz ? '번 문항' : '라운드') +
      (status ? ' · ' + phases[status] : ' · 미진행') +
      (n > s.progress.gameEnds[games[selected]] && status !== 'SKIPPED' ? ' · 집계 제외' : '') +
      '</option>'
    );
  }).join('');
  const locked = lockedStep(s, selected);
  const unstarted = quiz ? !Object.keys(s.progress.quizTotals).length : count && !rounds(s, selected).length;
  const result = isResult(selected);
  const resetLabel = result
    ? '발표 전으로 이동'
    : quiz
      ? '퀴즈 전체 초기화 후 이동'
      : count
        ? '게임 전체 초기화 후 이동'
        : '초기화 후 이동';
  let tip = '이 단계로 이동하면 기록을 유지합니다. 초기화하면 선택한 단계부터 새로 시작합니다.';
  if (selected === 'END') tip = '저장된 종료 화면으로 이동합니다.';
  else if (locked) tip = '게임 3 시작 후에는 개별 문항을 수정할 수 없습니다. 퀴즈 전체 초기화는 가능합니다.';
  else if (selected === 'CHOICE_4') tip = '각 조의 찬스를 다시 정합니다. 이미 사용한 횟수와 채점은 유지됩니다.';
  else if (selected === 'VOTE_3') tip = '다시 투표하면 퀴즈 답안과 개인 점수를 유지하고 조별 집계 방식만 다시 정합니다.';
  else if (result) tip = '발표 전으로 돌아가면 점수와 순위는 그대로 두고 빔에서 결과를 숨깁니다.';
  else if (count)
    tip = '전체 초기화는 출전자 설정부터 다시 시작합니다. ' +
      (unstarted
        ? '게임 시작 후에는 개별 ' + label + '도 초기화할 수 있습니다.'
        : '선택한 ' + label + '만 초기화하면 나머지 기록은 유지됩니다.');
  else if (vote) tip = '이 선택의 투표만 지우고 인원 확인부터 시작합니다. 제외 체크는 유지됩니다.';
  else if (['LOBBY', 'ATTENDANCE'].includes(selected)) tip = '모두 로그아웃하고 최초 접속 시각을 지웁니다. 제외 체크와 게임 기록은 유지됩니다.';
  else if (selected === 'PRACTICE') tip = '연습을 초기화하면 자동 지급한 조별 점수도 취소됩니다. 직접 추가한 점수는 유지됩니다.';
  else if (selected.startsWith('DRAW_')) tip = name(selected) + ' 한 회차만 초기화합니다. 제외 체크와 다른 추첨 기록은 유지합니다.';
  return (
    '<section class="navigator"><div class="nav-current"><strong>현재　' +
    esc(name(current)) +
    '</strong><span>' +
    progressText(s) +
    ' · ' +
    esc(phases[s.phase] ?? s.phase) +
    '</span></div>' +
    '<div class="nav-target"><div class="row"><strong>' +
    stepNo(selected) +
    '　' +
    esc(name(selected)) +
    '</strong>' +
    (count ? '<select id="target-number" aria-label="이동할 ' + label + '">' + numbers + '</select>' : '') +
    '</div><p>' +
    tip +
    '</p><div id="navigation-error" role="alert"></div><div class="actions">' +
    '<button class="primary" data-cmd="navigate">이 단계로 이동</button>' +
    (count && !unstarted && !locked
      ? '<button class="restart" data-cmd="restart-step">선택 ' + label + '만 초기화</button>'
      : '') +
    (selected === 'END'
      ? ''
      : '<button class="restart" data-cmd="reset-step">' + resetLabel + '</button>') +
    '</div></div><div class="nav-grid">' +
    grid +
    '</div></section>'
  );
}

export const isResult = (key) => key.startsWith('RESULT_') || key === 'FINAL';

export function endGameWarning(s) {
  if (s.scene === 'QUIZ') {
    const n = s.progress.quizNumber;
    if (n === s.config.quizItems.length || s.quizLockedAt) return '';
    const now = s.phase === 'OPEN'
      ? '지금 응답을 마감하고 접수된 답까지 채점합니다. 미응답은 0점입니다.\n'
      : '';
    const reveal = s.phase !== 'REVEALED' ? '이번 문항의 정답 화면을 건너뛰고 ' : '';
    return '퀴즈를 ' + n + '번까지 집계하고 조기 종료할까요?\n\n' + now +
      '이후 문항은 개인 점수와 조별 정답률에서 제외합니다.\n' + reveal + '개인 순위를 바로 공개합니다.';
  }
  const order = s.scene === 'SILENT_ORDER';
  const list = order ? s.order : s.platform;
  const done = r => ['FINAL','RESULTS_SHOWN'].includes(r.status);
  const current = list.find(r => r.number === s.activeRoundNo);
  const include = list.filter(r => r.number <= current.number && done(r));
  const pending = list.filter(r => !done(r) && r.status !== 'SKIPPED');
  const later = list.filter(r => r.number > current.number && done(r));
  if (!pending.length && !later.length) return '';
  const names = rows => rows.map(r => r.number + 'R').join(' · ');
  const lines = ['게임 ' + games[s.scene] + '을 조기 종료하고 순위로 이동할까요?', '',
    '집계할 라운드　' + names(include)];
  if (later.length) lines.push('기록 보관 · 집계 제외　' + names(later));
  if (pending.length) {
    lines.push('생략할 라운드　' + names(pending));
    if (pending.includes(current))
      lines.push('', '현재 ' + current.number + '라운드는 미확정입니다. 포함하려면 취소 후 먼저 결과를 확정하세요.');
    if (pending.some(r => !['DRAFT','SETUP'].includes(r.status)))
      lines.push(order ? '미확정 채점과 감점은 지우고 사용한 찬스를 돌려줍니다.' :
        '생략할 라운드의 도전·성공 입력을 지우고 타이머를 종료합니다.');
  }
  return lines.join('\n');
}

export function resetWarning(key) {
  if (isResult(key)) return name(key) + ' 발표 전으로 이동할까요? 점수와 순위는 유지됩니다.';
  const effects = {
    LOBBY: '참가자 전원을 로그아웃하고 최초 접속 시각을 지웁니다. 명단과 제외 체크, 게임 기록은 유지됩니다.',
    ATTENDANCE: '참가자 전원을 로그아웃하고 입장 기록을 지웁니다. 제외 체크와 수동으로 지급한 출석 점수는 유지됩니다.',
    PRACTICE: '모든 연습 응답과 연습에서 자동 지급한 조별 점수를 지우고 연습 문제 시작 전으로 돌아갑니다.',
    PLATFORM: '추가 라운드를 포함한 모든 도전·성공 기록과 게임 1 및 최종 순위를 지웁니다. 출전자 설정 후 1라운드부터 시작합니다.',
    SILENT_ORDER: '모든 라운드의 출전자·채점·감점·찬스와 게임 3 및 최종 순위를 지웁니다. 퀴즈 점수 잠금이 풀리고 출전자 설정부터 시작합니다.',
    CHOICE_4: '네 조의 찬스 선택을 지웁니다. 기존 라운드의 찬스 사용 기록과 채점은 유지합니다.',
    QUIZ: '모든 문항의 응답과 점수, 퀴즈 및 최종 순위를 지웁니다. 선택 3과 게임 3의 기존 정답표·채점은 유지합니다. 출전자를 확정하고 1번부터 시작합니다.',
  };
  const effect = effects[key] ?? (key.startsWith('DRAW_')
    ? name(key) + '의 수상자와 진행 기록을 지웁니다. ' +
      (key === 'DRAW_2' ? '6종목 기록과 개인 합계를 지우고 역전의 질주로 돌아갑니다. ' :
        ['DRAW_4','DRAW_5','DRAW_6'].includes(key) ? '예선부터 다시 진행합니다. ' : '기본 코스가 다시 선택됩니다. ') +
      '제외 체크와 다른 추첨 기록은 유지합니다.'
    : '이 선택의 표를 지우고 인원 확인부터 시작합니다. 제외 체크는 유지됩니다. ' +
      (key === 'VOTE_3' ? '퀴즈 응답과 개인 점수는 유지되고 퀴즈 및 최종 순위는 다시 집계해야 합니다.' : ''));
  return name(key) + ' 초기화 후 이동할까요?\n\n' + effect + '\n초기화는 되돌릴 수 없습니다.';
}

export function restartWarning(key, number) {
  const target = name(key) + (number ? ' ' + number + (key === 'QUIZ' ? '번 문항' : '라운드') : '');
  const effect =
    key === 'PLATFORM'
      ? '이 라운드의 도전·성공 인원과 점수를 초기화하고 도전 인원을 자동으로 다시 채웁니다.'
      : key === 'SILENT_ORDER'
        ? '이 라운드의 출전 명단과 O/X, 감점, 찬스 사용 및 점수를 초기화합니다.'
        : key === 'QUIZ'
          ? '해당 문항의 이전 점수를 빼고 새 답변을 받습니다.'
          : key === 'PRACTICE'
            ? '연습 응답과 자동 지급한 조별 점수를 지우고 휴대폰에 OX 문제를 다시 엽니다.'
            : '이번 선택의 득표를 초기화하고 인원 확인부터 시작합니다. 제외 체크는 유지됩니다.';
  return target + '\n\n' + effect + '\n다른 단계의 기록은 유지됩니다. 다시 시작할까요?';
}
