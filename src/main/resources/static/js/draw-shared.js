import { courses } from '../luck/courses.js';
import { prizeLabel } from './poll.js';
export { courses };
export const channelName = 'stephens-luck-v1';
export const readyKey = (d) => [d.id ?? d.drawId, d.setupVersion, d.courseIndex].join('/');
export const finished = (d) => !!d?.series?.awards.length || d?.winner != null || !!d?.survivors?.length || !!d?.noWinner;
export const awarded = (d) => d.series?.awards.length ? d.series.awards : d.winner != null ? [d.winner] : [];
export const fixedEntries = d => d.series && (d.series.step !== 'READY' || d.series.rounds.length || d.series.qualified.length);
export const isRunning = (d) => d?.runId != null && !finished(d);
export const serial = (n) => String(n).padStart(2, '0');
export const drawLabel = (d) =>
  d.bonusNo ? 'BONUS ' + serial(d.bonusNo) : d.slot ? prizeLabel(d.slot) : '게임 ' + d.game + ' 이전 추첨';
export const courseName = (i) =>
  i == null ? '코스 미선택' : (i < 4 ? serial(i + 1) : '연결') + ' · ' + courses[i];

export function winnerLabel(draw, id = draw.winner) {
  const m = draw.members.find((m) => m.id === id);
  if (!m) return '';
  const same = draw.members.filter((v) => v.teamNo === m.teamNo && v.name === m.name);
  return (m.teamNo ? m.teamNo + '조' : '미배정') + ' · ' + m.name + (same.length > 1 ? ' #' + m.id : '');
}
