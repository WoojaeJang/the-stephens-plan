import { esc } from './poll.js';
import { prizeRules, seriesGames, testInfo } from './test-games.js';
import { serial } from './draw-shared.js';

const gameName = kind => testInfo({testGame:kind}).name;
const team = person => person.teamNo ? person.teamNo + '조' : '';
const title = text => `<div class="series-kicker">MINI GAME HEAVEN　 /　 ${text}</div>`;

function ribbon(number, complete=false) {
  return '<ol class="series-track">' + seriesGames.map((game,index) =>
    `<li class="${index+1===number?'current':index<number?'past':''}">
       <small>${index < number-(complete?0:1) ? '✓' : serial(index+1)}</small>${gameName(game)}</li>`
  ).join('')+'</ol>';
}

const symbols = {
  RACE: '<path d="M20 82h95M8 98h98M28 66h20m9-11 12-18 24 3 16 12h21M81 41 69 68l26 11-11 25M68 68 48 89H26"/><circle cx="99" cy="23" r="9"/>',
  STRIKE: '<circle cx="78" cy="63" r="48"/><circle cx="78" cy="63" r="27"/><circle cx="78" cy="63" r="5"/><path d="m16 112 62-49m-20-1 20 1-5 20"/>',
  STOPWATCH:'<circle cx="79" cy="69" r="45"/><path d="M79 24V10m-12 0h24m23 25 10-10M79 38v31l18-14"/>',
  GREED:'<rect x="26" y="18" width="108" height="92" rx="8"/><circle cx="80" cy="64" r="31"/><path d="M80 40v48m-21-36 42 24m-42 0 42-24M37 34v12m0 36v12"/>',
  UNIQUE:'<path d="M49 18 33 110m50-92-16 92M18 47h78M13 81h76m14-27 20-20v62m-16 0h32"/>',
  TERRITORY:'<path d="m20 28 57-17 62 24-12 65-44 12-62-15Zm35-10 12 50-46 29m46-29 36-15 36-18m-36 18 24 47M67 68l16 44"/><circle cx="42" cy="51" r="5"/><circle cx="87" cy="31" r="5"/><circle cx="98" cy="85" r="5"/>'
};

export function introduction(d) {
  const event=d.event;
  const time=d.testGame==='GREED' ? '3라운드 합산' : event.seconds+'초';
  return `<section class="series-display series-intro">
    <div class="series-art"><svg viewBox="0 0 160 128" aria-hidden="true">${symbols[d.testGame]}</svg></div>
    <div>${title('EVENT　'+serial(d.number)+' / 06')}
      <h1>${gameName(d.testGame)}</h1><p>${prizeRules[d.testGame]}</p>
      <div class="series-facts"><b>${time}</b><b>1위 ${event.maximum}점</b><b>등수마다 −${event.decrement}점</b></div>
      <small>미니게임 천국　·　6종목 합산 600점　·　개인 경품 1명</small></div>
    ${ribbon(d.number)}</section>`;
}

function change(v) {
  if (v==null) return '<span class="trend">첫 집계</span>';
  return `<span class="trend ${v>0?'rise':v<0?'fall':''}">${v===0?'—':(v>0?'▲ ':'▼ ')+Math.abs(v)}</span>`;
}

function leaders(d) {
  const result=d.step==='RESULT', last=d.number===6;
  const heading=result ? gameName(d.testGame)+' · 종목 결과' : last ? '최종 개인 순위' : '개인 종합 순위';
  const line=(index)=>{
    const row=d.rows[index];
    if (!row) return `<li class="blank"><i>${serial(index+1)}</i><b>—</b></li>`;
    return `<li class="${row.rank<=3?'leading':''}" style="--delay:${index*45}ms">
      <i>${serial(row.rank)}</i><b>${esc(row.label)} <small>${team(row)}</small></b>
      ${result?'<span>'+esc(row.mark)+'</span>':change(row.change)}
      <strong>${result?'+':''}${row.points}<small>점</small></strong></li>`;
  };
  const note = result ? !d.rows.length ? '유효 기록 없음　·　전원 0점' :
    (last?'잠시 후 최종 순위를 발표합니다':'다음 공개　·　개인 종합 순위') :
    last ? '경품 수상　·　'+esc(d.winner) : '다음 종목　·　'+gameName(seriesGames[d.number]);
  return `<section class="series-display series-leaders">
    <header>${title('EVENT　'+serial(d.number)+' / 06')}<h1>${heading} <em>TOP 10</em></h1></header>
    <div class="series-columns">${[0,5].map(start=>`<div><div class="series-fields"><span>순위</span><span>이름 · 조</span>
      <span>${result?'기록':'순위 변동'}</span><span>${result?'획득':'누적'}</span></div>
      <ol>${Array.from({length:5},(_,i)=>line(start+i)).join('')}</ol></div>`).join('')}</div>
    <p class="series-note">${note}</p>${ribbon(d.number,true)}</section>`;
}

function podium(d) {
  const tie=d.step==='TIE';
  const shown=tie||d.step==='FIRST' ? 1 : d.step==='SECOND' ? 2 : 3;
  const top=d.rows.filter(t=>t.rank===1);
  const heading=tie?'공동 1위 · 특별 추첨':shown===1?'미니게임 천국 우승자':'개인 종합 '+shown+'위';
  const names=rows=>rows.map(t=>`<b>${esc(t.label)} <small>${team(t)}</small></b>`).join('');
  const cards = [2,1,3].map(rank=>{
    const group=d.rows.filter(t=>t.rank===rank);
    return `<article class="place-${rank} ${rank>shown?'revealed':''} ${rank<shown?'locked':''}">
      <i>${rank<shown?'◆':rank+'위'}</i>
      <div>${rank<shown?'공개 대기':group.length?names(group):'—'}</div>
      <strong>${group.length?group[0].points+'점':''}</strong></article>`;
  }).join('');
  const many = d.rows.length > 6;
  return `<section class="series-display series-finale">
    <header>${title('GRAND FINALE')}<h1>${heading}</h1></header>
    ${many?'<div class="series-list">'+names(d.rows.filter(t=>t.rank===shown))+'</div>':'<div class="series-podium">'+cards+'</div>'}
    <p class="series-note">${tie?'공동 1위 '+top.length+'명 중 한 명을 추첨합니다':shown===1?'경품 수상　✦　'+esc(d.winner):'6종목 합산　·　600점 만점'}</p>
  </section>`;
}

export function seriesCard(d) {
  if (d.slot===2) return ['RESULT','TOTAL','FINAL_TABLE'].includes(d.step) ? leaders(d) : podium(d);
  const qualified=d.step==='QUALIFIED', done=d.step==='DONE';
  const caption=qualified ? '예선 통과 '+d.selected.length+'명' : done ? '경품 수상자' : d.slot===4?'오프라인 결승 진출':'장기자랑 무대 진출';
  const note=qualified ? (d.selected.length===3 && d.slot!==5 ? '세 분은 무대로 나와 주세요' :
    {4:'다음 경기　·　붕괴의 순간',5:'최종 레이스　·　① → ② → ③ → ④',6:'다음 경기　·　황금 왕관 쟁탈전'}[d.slot]) :
    done ? '축하합니다!' : d.slot===4?'세 분은 무대로 나와 주세요. 승자 한 분께 경품을 드립니다.':'세 분은 무대로 나와 주세요. 한 분씩 30초 동안 장기를 보여 주세요.';
  const rows=done && d.slot===4 ? [{label:d.winner,teamNo:d.winnerTeamNo}] : d.selected;
  return `<section class="series-display series-finale">
    <header><div class="series-kicker">PRIZE　/　${serial(d.slot)}</div><h1>${caption}</h1></header>
    <div class="series-list ${rows.length<=3?'few':''}">${rows.map(t=>`<b>${esc(t.label)} <small>${team(t)}</small></b>`).join('')}</div>
    <p class="series-note">${note}</p></section>`;
}
