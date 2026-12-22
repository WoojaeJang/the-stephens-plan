// Shared hand symbols for the laptop, projector and phone.
export const hands = { SCISSORS: '가위', ROCK: '바위', PAPER: '보' };
export const rpsRule = rules => rules.tiesSurvive ? '이기거나 비기면 생존' : '이겨야 생존';
export const rpsMode = rules => rules.randomHost ? '무작위 선택' : '직접 선택';

const paths = {
  SCISSORS: 'M22 55 Q14 51 13 40 L13 32 Q14 24 22 30 L15 13 C12 5 21 2 24 9 L32 26 L39 7 C42 0 50 4 47 12 L40 30 Q50 28 50 37 L49 44 Q47 52 40 55 Z M22 30 L25 36 Q27 41 22 43 Q17 44 15 39 M40 30 H32 Q26 30 28 36 Q29 40 38 40 Q32 42 32 48 M24 39 Q27 44 32 40',
  ROCK: 'M20 55 Q12 50 11 38 V24 Q12 17 20 20 V17 Q22 10 30 14 Q35 7 40 15 Q49 12 50 20 V36 Q52 48 43 55 Z M20 20 V30 Q20 35 25 35 Q30 35 30 30 V14 M40 15 V30 Q40 36 35 36 Q30 36 30 30 M40 30 Q46 35 50 29 M12 30 Q14 36 20 32 M49 34 H34 Q28 34 29 40 Q30 44 39 43 Q33 46 34 49',
  PAPER: 'M22 55 Q19 51 14 43 L5 32 C1 26 8 21 13 27 L19 32 L16 13 C15 6 23 5 24 12 L27 27 V7 C27 1 35 1 35 7 V26 L38 10 C39 4 47 6 46 12 L44 29 L49 18 C52 12 58 16 56 22 L52 38 Q51 48 43 55 Z M19 32 Q29 34 30 44',
};

export function handIcon(hand) {
  return `<svg viewBox="0 0 64 64" width="1em" height="1em" fill="none" stroke="currentColor"
    stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path d="${paths[hand]}"/></svg>`;
}

export function handButtons(admin = false) {
  return Object.entries(hands).map(([hand,name]) =>
    `<button type="button" ${admin ? 'data-cmd="draw-rps-pick"' : ''} data-hand="${hand}"
       aria-pressed="false">${handIcon(hand)}${name}</button>`).join('');
}
