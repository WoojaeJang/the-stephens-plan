import { randomPhone } from './play-random.js';
import { $, esc, api, notice, poll } from './poll.js';
import { letter, quizCaption, quizGrid } from './quiz-options.js';
const content = $('#phone-content'),
  initial = content.innerHTML;
let current = null,
  key = '',
  pending = null,
  choice = null,
  receipt = null,
  signing = false,
  signed = false;
const random = randomPhone(content, () => refresh());
function login() {
  random.clear();
  if (!$('#phone-login')) content.innerHTML = initial;
  $('#identity').textContent = '';
  signed = false;
  current = null;
  key = '';
  choice = null;
  pending = null;
  receipt = null;
}
function showChoice() {
  for (const button of content.querySelectorAll('[data-answer]')) {
    button.setAttribute('aria-pressed', String(button.dataset.answer === choice?.optionId));
  }
  $('#answer-submit').disabled = !choice;
  $('#answer-tip').textContent = choice
    ? '제출 전에는 다른 보기로 바꿀 수 있어요.'
    : '보기를 고른 뒤 제출하기를 눌러 주세요.';
}

function promptBody(prompt) {
  if (prompt.scene === 'PRACTICE' || prompt.scene === 'QUIZ')
    return `<header class="quiz-header"><div class="eyebrow">${esc(quizCaption(prompt.scene, prompt.number))}</div>
      <h1>답을 고르세요</h1></header>${quizGrid(prompt.options, { phone: true })}`;
  const buttons = prompt.options.map((o, i) =>
    `<button type="button" data-answer="${esc(o.id)}"><b>${letter(i)}</b>${esc(o.label)}</button>`);
  return `<div class="eyebrow">응답 접수 중</div><h1>${esc(prompt.text)}</h1>
    <div class="answers">${buttons.join('')}</div>`;
}

function render(s) {
  signed = true;
  current = s;
  $('#identity').textContent = (s.me.teamNo ? s.me.teamNo + '조 · ' : '') + s.me.name;
  if (s.game) {
    key = 'GAME';
    choice = null;
    random.render(s.game);
    return;
  }
  if (key === 'GAME') random.clear();
  const id = s.prompt?.id;
  const screen = id && receipt === id ? 'SUBMITTED' : id && pending === id ? 'SUBMITTING' : s.screen;
  if (choice?.id !== id || (screen !== 'ANSWER' && screen !== 'SUBMITTING')) choice = null;
  const next = screen + '/' + (id ?? '');
  if (next === key) return;
  key = next;
  if (screen === 'ANSWER') {
    content.innerHTML = `<section class="phone-card question">${promptBody(s.prompt)}
      <div class="answer-actions"><p id="answer-tip" role="status"></p>
        <button type="button" id="answer-submit" class="primary" disabled>제출하기</button>
      </div></section>`;
    showChoice();
  } else {
    const done = screen === 'SUBMITTED',
      sending = screen === 'SUBMITTING';
    content.innerHTML =
      '<section class="phone-wait"><div class="orb ' +
      (done ? 'done' : '') +
      '">' +
      (done ? '✓' : sending ? '···' : '✧') +
      '</div><span class="eyebrow">' +
      (done ? 'ANSWER RECEIVED' : sending ? 'SUBMITTING' : 'STAND BY') +
      '</span><h1>' +
      (done ? '제출 완료' : sending ? '답을 보내는 중' : '다음 장면을 기다려 주세요') +
      '</h1><p>' +
      (done
        ? '답이 저장됐어요. 다음 문항이 열리면 자동으로 바뀝니다.'
        : sending
          ? '잠시만 기다려 주세요.'
          : '빔 화면과 사회자의 안내를 따라 주세요.') +
      '</p></section>';
  }
}
const phoneDigits = (value) => value.replace(/\D/g, '');

function displayPhone(value) {
  const digits = phoneDigits(value);
  let text = digits.slice(0, 3);
  if (digits.length >= 3) text += '-' + digits.slice(3, 7);
  if (digits.length >= 7) text += '-' + digits.slice(7, 11);
  return text;
}

// Use digit offsets for editing. Browsers may delete a separator before the input event.
function setPhone(field, digits, offset) {
  field.value = displayPhone(digits);
  field.dataset.formatted = field.value;
  const pos = displayPhone(digits.slice(0, offset)).length;
  field.setSelectionRange(pos, pos);
}

content.addEventListener('beforeinput', e => {
  const field = e.target;
  if (field.name !== 'phone' || e.isComposing) return;
  field.dataset.formatted = field.value;
  if (!e.cancelable || field.selectionStart !== field.selectionEnd) return;
  const pos = field.selectionStart;
  const backward = e.inputType === 'deleteContentBackward';
  const forward = e.inputType === 'deleteContentForward';
  if (!(backward && field.value[pos - 1] === '-') && !(forward && field.value[pos] === '-')) return;
  e.preventDefault();
  const digits = phoneDigits(field.value);
  const index = phoneDigits(field.value.slice(0, pos)).length - (backward ? 1 : 0);
  setPhone(field, digits.slice(0, index) + digits.slice(index + 1), index);
});

content.addEventListener('input', e => {
  const field = e.target;
  if (field.name !== 'phone' || e.isComposing) return;
  const old = field.dataset.formatted ?? '';
  const digits = phoneDigits(field.value).slice(0, 11);
  let pos = phoneDigits(field.value.slice(0, field.selectionStart)).length;
  if (old.length > field.value.length && digits === phoneDigits(old) && e.inputType?.startsWith('delete')) {
    if (e.inputType !== 'deleteContentForward') pos = Math.max(0, pos - 1);
    return setPhone(field, digits.slice(0, pos) + digits.slice(pos + 1), pos);
  }
  setPhone(field, digits, pos);
});

document.addEventListener('submit', async (e) => {
  if (e.target.id !== 'phone-login') return;
  e.preventDefault();
  if (signing) return;
  signing = true;
  try {
    await api('/api/play/session', 'POST', { phone: phoneDigits(e.target.phone.value) });
    signed = true;
    await refresh();
  } catch (err) {
    notice(err.status === 403 ? '등록한 번호와 참석 상태를 확인해 주세요.' : err.message);
  } finally {
    signing = false;
  }
});
content.addEventListener('click', async (e) => {
  if (current?.screen !== 'ANSWER' || !current.prompt || pending != null) return;
  const id = current.prompt.id;
  const option = e.target.closest('[data-answer]');
  if (option) {
    choice = { id, optionId: option.dataset.answer };
    showChoice();
    return;
  }
  if (!e.target.closest('#answer-submit') || choice?.id !== id || receipt === id) return;
  const { optionId } = choice;
  pending = id;
  render(current);
  try {
    await api('/api/play/prompts/' + id + '/answers', 'POST', { optionId });
    receipt = id;
  } catch (err) {
    notice(err.message);
  } finally {
    pending = null;
    if (current) render(current);
    refresh();
  }
});
let checked = false;
const refresh = poll(
  async () => {
    if (checked && !signed) return;
    const s = await random.state();
    checked = true;
    render(s);
    if (s.game) return 500;
  },
  1000,
  (e) => {
    if (e.status === 401) {
      checked = true;
      login();
    } else notice(e.message);
  },
);
