import { prizeRules } from './test-games.js';
import { $, api, poll, scenes, phases, clockText } from './poll.js';

const order = Object.keys(scenes);
const groups = list => list.map(n => n + '조').join(' · ');
const spot = n => String(n).padStart(2, '0');
const nextPrize = s => s.startsWith('DRAW_') && Number(s.at(-1)) % 2 === 1;
const entry = '노트북에서 운영 메뉴 → 사회자 대본을 열고 전용 QR을 찍어 주세요.';

function vote(scene, s) {
  const question = {
    VOTE_1: '오늘 매 게임이 끝날 때 어떤 방식으로 함께할지 결정합니다. 평등과 경쟁, 어디에 한 표를 주시겠어요?',
    VOTE_2: '이번 선택은 여러분의 교류조를 이끌 두 사람의 운명을 정합니다. 장전된 총, 그리고 러시안 룰렛입니다.',
    VOTE_3: '다음 게임에서 개인 점수를 어떻게 조 점수로 바꿀지 결정합니다. 두 단어 중 하나를 선택해 주세요.',
  }[scene];
  if (s.phase === 'TIED') return ['두 선택이 동점입니다. 한 번 더 투표하겠습니다.', '재투표를 시작하고 인원을 다시 확인하세요.'];
  if (s.phase === 'ELECTION') return [
    '각 교류조에서 ' + s.role + ' 한 명을 뽑아 주세요. 정해지면 손을 들어 저에게 알려 주세요.',
    '교류조 명단에서 네 명을 각각 선택한 뒤 조장과 부조장을 발표하세요.',
  ];
  if (s.phase === 'APPOINTED') return [
    '네 조를 이끌 조장님, 부조장님입니다. 모두 일어나서 인사해 주세요. 큰 박수 부탁드립니다!',
    '네 조의 이름을 확인한 후 게임 1로 넘어가세요.',
  ];
  if (s.phase === 'REVEALED') {
    const result = {
      VOTE_1: s.choice === '경쟁' ? '상위 두 조는 천국조, 하위 두 조는 연옥조입니다.' : '매 게임이 끝나면 네 조가 함께합니다.',
      VOTE_2: s.choice === '장전된 총' ? '임시조장님이 조장이 됩니다. 이제 부조장을 모시겠습니다.' : '임시조장님이 부조장이 됩니다. 이제 조장을 모시겠습니다.',
      VOTE_3: '다음 게임에서는 각자 받은 점수를 모두 더한 뒤, 조원별 총점의 ' +
        (s.method === 'MEAN' ? '평균을' : '중앙값을') + ' 조 점수로 사용합니다.',
    };
    return ['여러분의 선택은 ‘' + s.choice + '’입니다. ' + result[scene], '빔에 나온 득표수와 두 선택의 의미를 짚어 주세요.'];
  }
  if (s.phase === 'CLOSED') return ['투표를 마감했습니다. 이제 결과를 확인해 볼까요?', '집계 대상을 확인한 뒤 결과를 공개하세요.'];
  return [question, s.phase === 'OPEN' ? '미응답자를 확인하고 투표를 마감하세요.' : '참여 인원을 확정하고 투표를 시작하세요.'];
}

function question(scene, s) {
  const practice = scene === 'PRACTICE';
  if (s.phase === 'CLOSED') return ['여기까지 받겠습니다. 정답은 무엇일까요?', '정답 공개를 누르세요.'];
  if (s.phase === 'REVEALED') {
    const index = s.options?.findIndex(o => o.id === s.correct) ?? -1;
    const answer = index >= 0 ? (s.options.length === 4 ? 'ABCD'[index] + '번, ' : '') + s.options[index].label : '';
    const reveal = answer ? '정답은 ‘' + answer + '’입니다.' : '정답을 확인해 주세요.';
    if (practice && !s.hasWinner)
      return [reveal + ' 이번에는 정답자가 없었습니다.', '연습을 다시 시작하거나 선택 1로 넘어가세요.'];
    if (practice) return [
      reveal + ' 가장 빠르게 맞힌 분께 개인 경품을 드립니다. 조별 평균도 함께 확인하겠습니다.',
      '개인 경품 한 개를 전달하세요. ' +
        (s.awarded ? '조별 보너스는 자동으로 지급됐습니다.' : '조별 보너스 내역을 확인하세요.'),
    ];
    const last = s.number === s.quizTotal;
    const next = last ? '개인 순위부터 발표하세요.' : '다음 문항을 열거나 시간이 부족하면 조기 종료로 개인 순위를 발표하세요.';
    return [reveal + (s.explanation ? '\n\n' + s.explanation : last ? ' 마지막 문제까지 수고하셨습니다!' : ' 이번 문항 상위 열 분을 확인해 주세요.'),
      [s.after, next].filter(Boolean).join('\n')];
  }
  if (s.phase === 'OPEN') {
    const options = s.options?.map((o,i) => s.options.length === 4 ? 'ABCD'[i] + '. ' + o.label : o.label);
    return [s.text, s.cue || '제출 인원을 확인한 뒤 문항을 마감하세요.', options?.join(options.length === 4 ? '\n' : '　/　')];
  }
  return practice ? [
    '먼저 연습 문제입니다. 가장 먼저 맞힌 한 분에게 경품을 드립니다. 조별 평균 1위부터 30점, 20점, 10점도 걸려 있습니다.',
    '문항을 시작하고 문제를 읽어 주세요. 휴대폰에서는 답을 고른 뒤 제출해야 합니다.',
  ] : [
    '두 번째 게임, 찰나의 판단입니다. 문제는 앞 화면에만 나옵니다. 휴대폰에서 답을 고르고 제출해 주세요. 정답을 빨리 보낼수록 높은 점수를 받습니다.',
    '출전 명단을 확인하고 게임 설명을 보여 주세요. 게임 시작 후 문항을 열면 바로 응답을 받습니다.',
  ];
}

function cue(scene, s) {
  if (s.prizeStep) {
    if (scene === 'DRAW_2') {
      if (s.prizeStep === 'RESULT') return ['이번 종목 상위 열 분의 기록과 획득 점수입니다.', '개인 종합 순위 또는 마지막 시상대로 진행하세요.'];
      if (s.prizeStep === 'TOTAL') return ['지금까지의 개인 순위와 순위 변동입니다.', '다음 종목 소개를 누르고 규칙을 읽은 뒤 시작하세요.'];
      if (s.prizeStep === 'TIE') return ['공동 1위가 나왔습니다. 이분들 중 한 분께 경품을 드립니다.', '공동 1위 특별 추첨을 누르세요.'];
      if (['THIRD','SECOND'].includes(s.prizeStep)) return ['미니게임 천국의 최종 순위를 공개합니다!', '이름과 점수를 읽고 다음 순위를 공개하세요.'];
      if (s.draw !== 'CONFIRMED') return ['여섯 종목 합산 600점, 개인전입니다. ' + prizeRules[s.prizeGame],
        '빔 화면에 나온 종목을 소개해 주세요. 참가자는 기존 휴대폰 화면에서 계속 참여합니다.'];
    }
    if (scene === 'DRAW_4') return s.draw === 'CONFIRMED' ? ['결승에서 승리한 한 분, 축하합니다!', '상품을 전달하고 다음 순서로 진행하세요.'] :
      ['운명의 문과 붕괴의 순간을 통과한 세 분이 무대에서 대결합니다.', '결승이 끝나면 세 명 중 실제 승자를 선택해 공개하세요.'];
    if (scene === 'DRAW_5' && s.draw !== 'CONFIRMED') return ['블랙홀에서 살아남은 절반이 네 코스를 이어 달립니다!', '통과자 공개 후 전체 코스를 준비하고 추첨을 시작하세요.'];
    if (scene === 'DRAW_6') return s.draw === 'CONFIRMED' ? ['멋진 공연을 보여 주신 세 분, 감사합니다!', '세 분께 경품을 전달하고 종합 시상으로 이동하세요.'] :
      ['가위바위보에서 승리하거나 비기면 생존합니다. 마지막에 왕관을 쓴 세 분은 무대로 나와 주세요!', '한 분씩 30초간 장기자랑을 하고 세 명 시상을 확정하세요.'];
  }
  if (s.draw || scene.startsWith('DRAW_')) {
    if (s.test) return ['잠시 특별 게임을 진행하겠습니다. 앞 화면에 집중해 주세요.', '테스트 종료 후 기존 진행으로 돌아가세요.'];
    if (s.draw === 'CONFIRMED') return ['축하합니다! 화면에 나온 당첨자께서는 손을 들어 주세요.',
      '경품을 전달하고 ' + (s.bonus ? '기존 진행으로 돌아가세요.' : nextPrize(scene) ? '두 번째 추첨을 준비하세요.' : '다음 순서로 넘어가세요.')];
    if (s.draw === 'RUNNING') return ['지금 앞서가는 구슬이 보이시나요? 결승선에 가장 먼저 도착하는 한 분을 함께 지켜봐 주세요.', '빔에서 당첨 결과가 나올 때까지 기다리세요.'];
    return [s.bonus ? '깜짝 선물을 준비했습니다. 이번 행운의 주인공은 누구일까요?' : '이번에는 경품이 걸려 있습니다. 내 이름이 적힌 구슬을 찾아보세요!',
      '참여 명단과 코스를 확인하고 추첨을 시작하세요.'];
  }
  if (scene.startsWith('VOTE_')) return vote(scene, s);
  if (scene === 'PRACTICE' || scene === 'QUIZ') return question(scene, s);
  if (scene.startsWith('RESULT_')) {
    if (s.phase === 'INDIVIDUAL') return [(s.questionCount ? s.questionCount + '문항을 집계했습니다. ' : '') + '먼저 개인 순위입니다. 각자의 총점을 확인해 주세요. 이어서 조별 순위를 발표하겠습니다.', '선택 3의 계산 방식을 다시 안내하고 조별 순위를 공개하세요.'];
    if (s.phase === 'CUMULATIVE') return ['지금까지의 누적 순위입니다. 연습 보너스와 추가 점수도 포함했습니다.',
      '네 조의 총점을 확인한 뒤 경품 추첨으로 넘어가세요.'];
    return s.phase === 'PUBLISHED'
      ? ['이번 게임 1위 조에 큰 박수 부탁드립니다!',
          scene === 'RESULT_3' ? '종합 순위는 시상식에서 공개합니다. 경품 추첨 5로 이동하세요.' :
            '이번 게임 결과를 안내하고 누적 점수표를 공개하세요.']
      : ['이번 게임이 끝났습니다. 어느 조가 가장 높은 점수를 받았을까요?', '순위와 동점 판정 기준을 확인한 뒤 공개하세요.'];
  }
  switch (scene) {
    case 'LOBBY': return [
      '여러분, 성탄 축하드립니다! 스테파노스 플랜에 오신 걸 환영합니다. 우측 상단 QR을 찍고 등록한 전화번호로 입장해 주세요.',
      '늦거나 불참하는 사람을 확인하세요. 제외 체크는 해제할 때까지 이어집니다.',
    ];
    case 'ATTENDANCE': return [
      s.first?.length ? '가장 먼저 입장을 마친 ' + groups(s.first) + '에 큰 박수 부탁드립니다!' : '우리 조 이름 옆에 입장 표시가 있나요? 가장 먼저 전원 입장한 조에 추가 점수를 드립니다.',
      '해당 조 점수 카드를 눌러 출석 보너스를 직접 지급하세요. 지급 내역을 확인하면 중복을 피할 수 있습니다.',
      s.total == null ? '' : '입장 ' + s.entered + ' / ' + s.total + '명',
    ];
    case 'PLATFORM':
      if (s.phase === 'ROUND_RUNNING') return ['시작합니다! 바닥에 닿지 않고 다섯을 셀 때까지 버텨 주세요.', '실패한 조는 한 명을 빼고 20초 동안 재정비합니다. 필요하면 일찍 종료하세요.'];
      if (s.phase === 'ROUND_ENDED') return ['시간이 끝났습니다. 스태프는 성공 인원을 알려 주세요.', '성공 인원을 정정하고 네 조의 결과를 동시에 공개하세요.'];
      if (s.phase === 'RESULTS_SHOWN') return ['각 조의 성공 인원과 점수를 확인해 주세요.', '다음 라운드를 진행하면 종이를 반으로 접습니다.'];
      if (s.phase === 'ATTEMPTS_SHOWN') return ['조별 도전 인원을 확인해 주세요. 준비되셨나요?', '네 조가 모두 준비되면 1분 타이머를 시작하세요.'];
      return ['첫 번째 게임, 최후의 발판입니다. 종이 위에서 5초를 버티세요. 바닥에 닿으면 한 명이 빠지고, 20초 동안 자리를 다시 잡습니다.',
        '조별 도전 인원을 확정한 뒤 1분 타이머를 시작하세요.'];
    case 'CHOICE_4': return [
      '이번에는 조별로 상의해 주세요. 권한은 대표 혼자 말없이 최대 두 쌍을 바꾸고, 소통은 한 명과 상의해 한 쌍을 바꿀 수 있습니다.',
      '휴대폰 투표 없이 대표와 찬스를 확인하세요.',
      s.limit == null ? '' : '권한 ' + s.authority + '초　·　소통 ' + s.communication + '초\n조별 총 ' + s.limit + '회',
    ];
    case 'SILENT_ORDER':
      if (s.phase === 'ALIGNING') return ['이번 차례인 분만 돌아서서 화면을 보고 줄을 서 주세요.', '주제를 읽지 마세요. 네 조가 모두 자리를 잡으면 다음 사람을 부르세요. 대표는 마지막입니다.'];
      if (s.phase === 'FINAL') return ['이번 라운드 채점이 끝났습니다. 조별 점수를 확인해 주세요.', '다음 라운드 출전자를 확인하거나 게임을 종료하세요.'];
      if (s.phase === 'CHANCE') return ['대표님들, 찬스를 사용하시겠습니까?', '찬스를 마치고 네 조가 모두 멈춘 뒤 정답을 공개하세요.'];
      if (s.phase === 'MARKING') return ['정답 순서와 함께 한 분씩 확인하겠습니다. 같은 값끼리는 자리를 바꿔도 됩니다.', '스태프 확인에 따라 O/X를 입력하세요. 반칙 감점은 따로 기록합니다.'];
      return ['마지막 게임, 침묵의 정렬입니다. 대표만 앞을 보고 나머지는 뒤를 돌아 주세요. 자신의 차례에만 돌아서서 말없이 순서를 정합니다.',
        '말과 몸짓으로 힌트를 주면 감점입니다. 매 라운드 대표를 포함해 같은 인원으로 진행하세요.'];
    case 'FINAL': return ['세 게임의 순위 점수와 추가 점수를 모두 더했습니다. 오늘의 우승 조를 발표하겠습니다!', '추가 점수와 최종 순위를 확인하고 시상하세요.'];
    case 'END': return ['서로에게 큰 박수 부탁드립니다. 함께해 주셔서 감사합니다. 모두 기쁜 성탄 보내세요!', '경품과 시상 내역을 확인하세요.'];
  }
}

let live, preview, lastKey;
let size = 23;
function resize(delta) {
  size = Math.max(18, Math.min(33, size + delta));
  document.documentElement.style.setProperty('--size', size + 'px');
  $('#smaller').disabled = size === 18;
  $('#larger').disabled = size === 33;
}
$('#smaller').onclick = () => resize(-1);
$('#larger').onclick = () => resize(1);
const select = $('#scenes');
for (const scene of order) select.add(new Option(scenes[scene], scene));
select.onchange = () => move(select.value);
$('#prev').onclick = () => move(order[select.selectedIndex - 1]);
$('#next').onclick = () => move(order[select.selectedIndex + 1]);
$('#live').onclick = () => move(live.scene);
function move(scene) {
  preview = scene === live.scene ? null : scene;
  render();
}
function status(text, warn = false) {
  $('#status').textContent = text;
  $('#status').classList.toggle('warn', warn);
}
function render() {
  const scene = preview || live.scene;
  const index = order.indexOf(scene);
  const s = preview ? {} : live;
  const stage = live.test ? '게임 테스트' : live.bonus ? '추가 경품' : scenes[live.scene];
  status((preview ? '미리보기　·　현재 ' : '● 진행 중　·　') + stage + (live.review ? '　·　빔은 이전 화면' : ''));
  const [speech, note, details] = cue(scene, s);
  const key = [scene, s.phase, s.round, s.number, s.draw, s.bonus, s.prizeStep, s.prizeGame, preview].join('/');
  if (lastKey !== key) window.scrollTo(0, 0);
  lastKey = key;
  $('main').hidden = $('nav').hidden = false;
  $('#position').textContent = spot(index + 1) + ' / ' + order.length;
  if (select.value !== scene) select.value = scene;
  const phase = preview ? '순서 미리보기' : scene === 'ATTENDANCE' && !s.draw ? '실시간 입장 현황' : phases[s.phase] ?? '';
  const title = s.round ? s.round + '라운드' : s.quizTotal && s.number ? s.number + ' / ' + s.quizTotal + '문항' : '';
  $('#phase').textContent = [title, phase, s.endsAt && s.phase === 'ROUND_RUNNING' ? clockText(s.endsAt) : ''].filter(Boolean).join('　·　');
  $('#speech').textContent = speech;
  $('#details').hidden = !details;
  $('#details').textContent = details ?? '';
  $('#note').textContent = note;
  const memo = $('aside'), article = $('article');
  if (s.cue && article.nextElementSibling === memo) article.before(memo);
  else if (!s.cue && article.previousElementSibling === memo) article.after(memo);
  $('#upcoming').textContent = order[index + 1] ? '다음 순서　' + scenes[order[index + 1]] : '마지막 순서';
  $('#prev').disabled = index === 0;
  $('#next').disabled = index === order.length - 1;
  $('#live').disabled = !preview;
  $('#live').textContent = preview ? '현재 순서로' : '자동 진행 중';
}
let code = location.hash.slice(1);
if (code) history.replaceState(null, '', location.pathname);
let signedOut = false;
poll(async () => {
  if (signedOut) return 5000;
  if (code) {
    await api('/api/mc/session', 'POST', { code });
    code = '';
  }
  const next = await api('/api/mc/state');
  if (next.scene === preview) preview = null;
  live = next;
  render();
}, 1000, error => {
  signedOut = error.status === 401 || error.status === 403;
  if (signedOut) $('main').hidden = $('nav').hidden = true;
  status(signedOut ? entry : '연결을 다시 확인하고 있습니다. 대본이 최신 순서와 다를 수 있습니다.', true);
});
