export const $ = (selector, root = document) => root.querySelector(selector);
export const esc = (value) =>
  String(value ?? '').replace(
    /[&<>"']/g,
    (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c],
  );
export const prizeLabel = n => '경품 추첨 ' + n;
export const practiceAverage = t => t.count ? (t.points / t.count).toFixed(2) : '—';
export const scenes = {
  LOBBY: '참가자 입장',
  ATTENDANCE: '출석체크',
  PRACTICE: '연습 OX',
  VOTE_1: '선택 1 · 평등과 경쟁',
  VOTE_2: '선택 2 · 직책 선출',
  PLATFORM: '최후의 발판',
  RESULT_1: '게임 1 결과',
  DRAW_1: prizeLabel(1),
  DRAW_2: prizeLabel(2),
  VOTE_3: '선택 3 · 퀴즈 점수 산정',
  QUIZ: '찰나의 판단',
  RESULT_2: '게임 2 결과',
  DRAW_3: prizeLabel(3),
  DRAW_4: prizeLabel(4),
  CHOICE_4: '선택 4 · 조별 찬스',
  SILENT_ORDER: '침묵의 정렬',
  RESULT_3: '게임 3 결과',
  DRAW_5: prizeLabel(5),
  DRAW_6: prizeLabel(6),
  FINAL: '종합 시상',
  END: '행사 종료',
};
export const phases = {
  READY: '진행 대기',
  VOTERS_CONFIRMED: '인원 확정',
  SETUP: '출전 준비',
  RULES: '게임 설명',
  ELECTION: '교류조 선출',
  APPOINTED: '조장·부조장 발표',
  ROUND_RUNNING: '도전 진행 중',
  ROUND_ENDED: '도전 종료',
  TEAM_CHOICE: '조별 선택',
  INDIVIDUAL: '개인 순위 공개',
  OPEN: '응답 접수 중',
  CLOSED: '접수 마감',
  REVEALED: '정답·결과 공개',
  TIED: '동수 · 재투표',
  DRAFT: '도전 인원 설정',
  ATTEMPTS_SHOWN: '도전 인원 공개',
  RESULTS_SHOWN: '성공 인원 공개',
  SKIPPED: '라운드 생략',
  ALIGNING: '정렬 진행 중',
  CHANCE: '찬스 진행 중',
  MARKING: '공개 채점',
  FINAL: '라운드 확정',
  PUBLISHED: '순위 공개',
  CUMULATIVE: '누적 점수표',
  DRAW: '추첨 진행',
};
// Both operator windows use the same saved round deadline on the event laptop.
export function clockText(endsAt) {
  const seconds = Math.max(0, Math.min(60, Math.ceil((endsAt - Date.now()) / 1000)));
  return seconds === 60 ? '01:00' : '00:' + String(seconds).padStart(2, '0');
}
export const topics = {
  AGE: '출생연도',
  BIRTH_MONTH: '생일 월',
  QUIZ_SCORE: '퀴즈 개인 총점',
  PHONE_LAST: '전화번호 끝자리',
  FIRST_LOGIN: '최초 접속 시각',
};
export const chance = { AUTHORITY: '권한', COMMUNICATION: '소통' };
export function topicTitle(topic, direction) {
  const text = {
    AGE: ['나이가 많은 순서대로', '나이가 어린 순서대로'],
    BIRTH_MONTH: ['생일이 이른 달부터', '생일이 늦은 달부터'],
    QUIZ_SCORE: ['퀴즈 점수가 낮은 순서대로', '퀴즈 점수가 높은 순서대로'],
    PHONE_LAST: ['전화번호 끝자리가 작은 순서대로', '전화번호 끝자리가 큰 순서대로'],
    FIRST_LOGIN: ['먼저 접속한 순서대로', '나중에 접속한 순서대로'],
  };
  return text[topic]?.[direction === 'DESC' ? 1 : 0] ?? '';
}
export function valueLabel(topic, value) {
  if (topic === 'FIRST_LOGIN')
    return new Date(value).toLocaleTimeString('ko-KR', {
      hour12: false,
      fractionalSecondDigits: 3,
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
    });
  return String(value) + ({ AGE: '년', BIRTH_MONTH: '월', QUIZ_SCORE: '점' }[topic] ?? '');
}
export const teams = [1, 2, 3, 4];
export const currentDraw = (s) => {
  const { draws, activeBonusId, collapseTest } = s.progress;
  if (collapseTest) return collapseTest;
  if (activeBonusId != null) return draws.find((d) => d.id === activeBonusId);
  if (!s.scene.startsWith('DRAW_')) return;
  const d = draws.find((d) => !d.bonusNo && d.slot === Number(s.scene.at(-1)));
  if (!d?.series) return d;
  const p = d.series;
  const qualifiersOnly = p.qualified.length && !p.finalists.length;
  return { ...d, testGame: p.kind, rpsRules: { randomHost: false, tiesSurvive: true },
    survivors: p.awards, members: qualifiersOnly ? d.members.filter(m => p.qualified.includes(m.id)) : d.members,
    excluded: qualifiersOnly ? [] : d.excluded };
};
export async function api(path, method = 'GET', body, revision) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (revision !== undefined) headers['X-Admin-Revision'] = String(revision);
  const res = await fetch(path, {
    method,
    headers,
    credentials: 'same-origin',
    cache: 'no-store',
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!res.ok) {
    let data = {};
    try {
      data = await res.json();
    } catch {}
    const error = new Error(data.message ?? '연결을 확인해 주세요.');
    error.status = res.status;
    error.code = data.code;
    throw error;
  }
  return res.status === 204 ? null : res.json();
}
let noticeTimer;
export function notice(message) {
  const node = $('#notice');
  node.textContent = message;
  node.classList.toggle('visible', Boolean(message));
  clearTimeout(noticeTimer);
  if (message) noticeTimer = setTimeout(() => node.classList.remove('visible'), 4200);
}
export function poll(read, interval, onError) {
  let busy = false,
    timer,
    again = false,
    delay = interval;
  async function tick() {
    if (busy) {
      again = true;
      return;
    }
    clearTimeout(timer);
    busy = true;
    try {
      const next = await read();
      delay = typeof next === 'number' && next > 0 ? next : interval;
    } catch (e) {
      onError?.(e);
      delay = Math.min(5000, Math.max(1000, delay * 2));
    } finally {
      busy = false;
      timer = setTimeout(tick, again ? 0 : delay);
      again = false;
    }
  }
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) tick();
  });
  window.addEventListener('online', tick);
  tick();
  return tick;
}
