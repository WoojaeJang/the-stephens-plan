const timed = ['STRIKE', 'STOPWATCH', 'UNIQUE', 'TERRITORY'];
export const timedChallenge = kind => timed.includes(kind);
export const challenges = [...timed, 'GREED'];
const games = {
  STRIKE: ['최후의 일격', 'THE LAST SHOT', '2분 안에 구슬을 당겼다 놓으세요. 마감 후 동시에 출발하고 멈춘 뒤 중앙에 가까운 순으로 당첨됩니다.'],
  STOPWATCH: ['시간의 지배자', 'MASTER OF TIME', '2분 안에 한 번 도전하세요. 2초 뒤 숫자가 가려집니다. 7.77초에 가깝게 손을 뗄수록 유리합니다.'],
  GREED: ['탐욕의 대가', 'THE PRICE OF GREED', '금고가 터지기 전 한 번만 획득하세요. 늦을수록 고득점! 놓치면 0점이며 3라운드 합산으로 결정합니다.'],
  UNIQUE: ['고독한 선택', 'THE LONE NUMBER', '2분 안에 1~50 중 하나를 고르세요. 혼자 고른 숫자 중 작은 순으로 당첨됩니다.'],
  TERRITORY: ['별의 영토', 'STELLAR DOMINION', '2분 안에 별을 하나 놓으세요. 각 지점은 가장 가까운 별의 땅이 됩니다. 넓은 땅을 차지한 순으로 당첨됩니다.'],
  COLLAPSE: ['붕괴의 순간', 'THE COLLAPSE', '15 × 15　·　5초마다 발판 붕괴'],
  GATE: ['운명의 문', 'THE GATE', '15초 동안 문을 고르고 바꿀 수 있습니다. 미선택자는 마감 때 무작위로 배정됩니다.'],
  RACE: ['역전의 질주', 'THE GREAT RACE', '휴대폰의 뛰기 한 번에 1m씩 전진합니다. 30초 동안 100m에 도전하세요.'],
  TAIL: ['꼬리의 제왕', 'KING OF TAILS', '꼬리 2개로 시작합니다. 몸통이 상대 꼬리에 닿으면 그곳부터 끝까지 가져갑니다. 꼬리가 0개면 탈락! 정한 인원만 남을 때까지 계속하며, 조기 종료 시 꼬리가 긴 순으로 당첨됩니다.'],
  ESCAPE: ['대탈출', 'THE GREAT ESCAPE', '회전하는 미로를 빠져나와 아래쪽 탈출선을 먼저 넘는 순서로 당첨됩니다. 민트색 벽은 곧 열립니다.'],
  CROWN: ['황금 왕관 쟁탈전', 'GOLDEN CROWN', '40초가 끝날 때 왕관을 가진 사람이 당첨됩니다. 획득 후 1초간 보호됩니다.'],
  RPS: ['스테파노를 이겨라', 'BEAT STEPHEN', '라운드가 끝날 때마다 생존자를 확인하세요. 게임을 종료하면 생존자 전원이 당첨됩니다.'],
  BLACK_HOLE: ['블랙홀', 'BLACK HOLE', '커지는 블랙홀에 닿으면 탈락합니다. 마지막까지 살아남으세요.'],
};

export function testInfo({ testGame = 'COLLAPSE' }) {
  const [name, title, rule] = games[testGame];
  const result = testGame === 'COLLAPSE' || testGame === 'BLACK_HOLE' ? '생존' : '당첨';
  const ranked = challenges.includes(testGame) || ['RACE', 'TAIL', 'ESCAPE'].includes(testGame);
  return { name, title, rule, result, ranked };
}

export const seriesGames = ['RACE', 'STRIKE', 'STOPWATCH', 'GREED', 'UNIQUE', 'TERRITORY'];
export const prizeRules = {
  RACE: '한 번 누르면 1m 전진합니다. 30초 안에 100m를 완주하세요. 미완주는 0점입니다.',
  STRIKE: '구슬을 당겨 방향과 힘을 정하세요. 멈춘 구슬이 중앙에 가까울수록 유리합니다. 구슬 중심이 출발선 위나 바깥이면 0점입니다.',
  STOPWATCH: '꾹 누르고 7.770초에 손을 떼세요. 2초 뒤 숫자가 가려집니다. 한 번만 도전하며 같은 오차는 공동 순위입니다.',
  GREED: '금고가 터지기 전에 ‘획득하기’를 누르세요. 놓치면 그 판은 0점입니다. 세 판의 합계로 순위를 정합니다.',
  UNIQUE: '1부터 50까지 숫자 하나를 고르세요. 혼자 고른 수 중 가장 작은 수가 1등입니다. 겹치면 0점입니다.',
  TERRITORY: '지도 위에 별을 하나 놓으세요. 가장 가까운 별이 그 땅을 차지합니다. 영토가 넓을수록 높은 점수를 받습니다.',
  GATE: '15초 안에 문을 고르세요. 탈락한 문을 피해 살아남으면 다음 게임에 진출합니다.',
  BLACK_HOLE: '절반이 남으면 생존자들만 네 코스를 잇는 마지막 구슬 레이스에 진출합니다.',
  CROWN: '서로 부딪혀 왕관을 빼앗으세요. 40초 뒤 왕관 세 개의 주인이 장기자랑 무대에 오릅니다.',
};
export function challengeClock(ms) {
  const s = Math.ceil(Math.max(0, ms) / 1000);
  return [Math.floor(s / 60), s % 60].map(n => String(n).padStart(2, '0')).join(':');
}
