import { teams } from './poll.js';

// Both screens use the published rank points. Raw scores never enter this table.
export function cumulativeTable(games, extras) {
  const columns = Object.keys(games).filter(key => key === '1' || key === '2');
  const rows = teams.map(team => {
    const extra = extras?.[team] ?? 0;
    const points = columns.map(key => games[key][team]);
    return { team, points, extra, total: points.reduce((sum, value) => sum + value, extra) };
  }).sort((a, b) => b.total - a.total);
  const number = value => value.toLocaleString('ko-KR');
  const heads = columns.map(key => `<th scope="col">게임 ${key}</th>`).join('');
  const body = rows.map(row => {
    const rank = rows.findIndex(other => other.total === row.total) + 1;
    const tied = rows.some(other => other.team !== row.team && other.total === row.total);
    const cells = row.points.map(value => `<td>${number(value)}</td>`).join('');
    return `<tr class="${rank === 1 ? 'leading' : ''}">
      <th scope="row"><small>${tied ? '공동 ' : ''}${rank}위</small>${row.team}조</th>
      ${cells}<td>${row.extra ? '+' : ''}${number(row.extra)}</td><td>${number(row.total)}</td></tr>`;
  }).join('');
  return `<table class="rank-table cumulative-table" aria-label="누적 점수표">
    <thead><tr><th scope="col">조</th>${heads}<th scope="col">추가 점수</th><th scope="col">총점</th></tr></thead>
    <tbody>${body}</tbody></table>`;
}
