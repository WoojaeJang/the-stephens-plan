import { esc } from './poll.js';

export const quizCaption = (scene, number) =>
  scene === 'PRACTICE' ? '연습 OX' : 'QUESTION ' + String(number).padStart(2, '0') + ' / 20';

export const letter = (index) => 'ABCD'[index];
// A reading and its question stay together on both projector screens.
export function quizHeading(text) {
  const lines = text.split(/\r?\n/);
  if (lines.length === 1) return text.length > 44 ? `<span class="long-question">${esc(text)}</span>` : esc(text);
  return lines.map((line, i) => {
    const kind = i === lines.length - 1 ? 'question-line'
      : /^\(.*\)$/.test(line.trim()) ? 'reading-ref' : 'reading-line';
    return `<span class="${kind}">${esc(line)}</span>`;
  }).join('\n');
}

export function optionText(options, index) {
  if (!options[index]) return '—';
  return (options.length === 4 ? letter(index) + '. ' : '') + options[index].label;
}

// Display letters describe positions. The submitted answer always uses the original option ID.
export function quizGrid(options, { phone = false, result } = {}) {
  const ox = options.length === 2;
  const reversed = ox && options[0].label.trim().toUpperCase() === 'X'
    && options[1].label.trim().toUpperCase() === 'O';
  const tiles = (reversed ? [options[1], options[0]] : options).map((o, i) => {
    const badge = ox ? '' : `<b class="quiz-key">${letter(i)}</b>`;
    const content = badge + `<span class="quiz-text">${esc(o.label)}</span>`;
    if (phone)
      return `<button type="button" class="quiz-tile" data-answer="${esc(o.id)}">${content}</button>`;
    const right = result?.correctId === o.id;
    const count = result
      ? `<small>${right ? '정답 · ' : ''}${esc(result.counts[o.id])}명</small>`
      : '';
    return `<div class="quiz-tile${right ? ' right' : ''}">${content}${count}</div>`;
  });
  return `<div class="quiz-grid${ox ? ' ox' : ''}${phone ? ' answers' : ''}">${tiles.join('')}</div>`;
}
