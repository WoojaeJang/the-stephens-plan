import { esc } from './poll.js';
import { serial } from './draw-shared.js';
import { challengeClock, prizeRules } from './test-games.js';

const tau = Math.PI*2;
const gold = '#ffda8b', mint = '#88f5d1', white = '#f6f8ff', muted = '#a2b5cc', rose = '#ff8881';
const clamp = x => Math.max(0,Math.min(1,x));
const leadIn = {
  STRIKE: '2분 안에 구슬을 당겨 방향과 힘을 정하세요. 손을 떼면 저장되고 마감 전까지 수정할 수 있습니다.',
  STOPWATCH: '2분 안에 한 번 도전하세요. 처음 2초만 시간이 보입니다. 손을 떼면 기록이 확정돼요.',
  GREED: '기다릴수록 점수가 올라갑니다. 각자 ‘획득하기’를 누르면 점수가 확정돼요. 금고가 먼저 터지면 이번 판은 0점입니다.',
  UNIQUE: '2분 안에 1~50 중 하나를 고르세요. 진행자가 일찍 마감할 수 있습니다. 마감 전까지 숫자를 바꿀 수 있어요.',
  TERRITORY: '2분 안에 휴대폰에서 별을 놓으세요. 겹친 별은 같은 땅을 똑같이 나눕니다.',
};

export function mountChallenge(ui) {
  const {field,seats,testGame:kind,index,limit,log,chime} = ui;
  const canvas = document.createElement('canvas');
  canvas.className = 'challenge-board';
  canvas.width = 1500;
  canvas.height = 1050;
  field.append(canvas);
  const c = canvas.getContext('2d');
  const font = getComputedStyle(field).fontFamily;
  c.scale(1.5,1.5);
  c.textAlign = 'center';
  c.textBaseline = 'middle';
  c.lineCap = 'round';
  const name = id => seats[index.get(id)].label;
  const ink = id => ui.color(index.get(id));
  const empty = { answered:[], moves:{}, order:[], cells:{}, frames:[] };
  let scene = empty, players = seats.map(p=>p.id), scores = {}, answered = new Set();
  let phase = 'WAIT', round = 1, reveal = false, elapsed = 0, origin = 0, raf, last = 0;
  let panelKey, exposed = 0;
  const n = seats.length;
  function text(str,x,y,size,color=white,max=1000,stroke=0) {
    c.font = '700 '+size+'px '+font;
    if (stroke) {
      c.lineWidth = stroke;
      c.strokeStyle = '#081324';
      c.strokeText(str,x,y,max);
    }
    c.fillStyle = color;
    c.fillText(str,x,y,max);
  }
  function fill(bg,edge,lw) {
    if (bg) { c.fillStyle = bg; c.fill(); }
    if (edge) { c.strokeStyle = edge; c.lineWidth = lw; c.stroke(); }
  }
  function ring(x,y,r,bg,edge,lw=1) {
    c.beginPath(); c.arc(x,y,r,0,tau); fill(bg,edge,lw);
  }
  function box(x,y,w,h,bg,edge,r=10) {
    c.beginPath(); c.roundRect(x,y,w,h,r); fill(bg,edge,1.6);
  }
  function ray(x,y,r1,r2,a,tint,lw=1.6) {
    c.beginPath();
    c.moveTo(x+r1*Math.cos(a),y+r1*Math.sin(a));
    c.lineTo(x+r2*Math.cos(a),y+r2*Math.sin(a));
    fill(null,tint,lw);
  }
  function star(x,y,r,tint) {
    c.beginPath();
    for (let k=0;k<8;k++) {
      const d=k%2?r*0.29:r;
      c.lineTo(x+d*Math.cos(k*tau/8),y+d*Math.sin(k*tau/8));
    }
    c.closePath();
    fill(tint);
  }
  function metal(x,y,r) {
    const g = c.createLinearGradient(x-r,y-r,x+r,y+r);
    ['#845025','#ffe19f','#8a5228','#ffe2a3','#af7842'].forEach((v,i)=>g.addColorStop(i/4,v));
    return g;
  }
  function heading(title,sub) {
    text(title,500,46,34,gold);
    text(sub,500,89,22,muted);
  }

  function strike() {
    const r = Math.min(18,940/n), frames=scene.frames;
    const frame = Math.min(Math.max(0,frames.length-1),elapsed/50);
    const frameNo = Math.floor(frame), mix = frame-frameNo;
    const xy = frames[frameNo], next = frames[frameNo+1] ?? xy;
    const done = reveal && elapsed>=6000;
    ring(500,350,348,metal(500,350,350));
    ring(500,350,340,'#0b2437','#f9ca78',2);
    for (let i=0;i<72;i++) ray(500,350, i%6 ? 329 : 322,336,i*tau/72,'#7eaab5');
    for (let i=5;i>0;i--) ring(500,350,i*54,i%2?'#143e52':'#103348','#6799a1',1.2);
    if (ui.competition) {
      c.setLineDash([8,6]);
      ring(500,350,310,null,rose,2.5);
      c.setLineDash([]);
    }
    for (let i=0;i<4;i++) ray(500,350,12,325,i*tau/4,'#8ce1db70');
    ring(500,350,34,'#88393c',gold,3);
    star(500,350,24,gold);
    for (const x of [80,920]) {
      star(x,294,14,gold);
      text(x===80?'중앙':'순위',x,343,23,white);
      text(x===80?'CENTER':'RANK',x,380,17,gold);
    }
    players.forEach((id,i)=>{
      const a = Math.PI/2+i*tau/n;
      const at = (j,base) => xy ? (xy[2*i+j]*(1-mix)+next[2*i+j]*mix)/10 : base;
      const x=500+at(0,310*Math.cos(a)), y=350+at(1,310*Math.sin(a));
      const ready = answered.has(id);
      const hue = ready || phase==='WAIT' || phase==='READY' ? ink(id) : '#687993';
      if (reveal && !ready) c.globalAlpha=0.35;
      ring(x,y+3,r,'#031124a8');
      const grad = c.createRadialGradient(x-r/3,y-r/2,0,x,y,r);
      grad.addColorStop(0,white); grad.addColorStop(0.5,hue); grad.addColorStop(1,'#172a41');
      ring(x,y,r,grad,hue,1.6);
      if ((!reveal && ready) || (done && scene.order.indexOf(id)>=0 && scene.order.indexOf(id)<limit))
        ring(x,y,r+3,null,done ? gold : mint,2.4);
      text(name(id),x,y+1,Math.min(16,r),white,r*2.36,3);
      c.globalAlpha=1;
    });
  }

  function digits() {
    const opened = reveal ? Math.min(50, Math.floor(elapsed/85)) : 0;
    heading(reveal?'단독 숫자 공개':'가장 작은 단독 숫자는?',reveal ? '단독 선택은 금색, 둘 이상은 붉은색으로 표시됩니다.' : '누군가와 겹치면 탈락합니다');
    const groups = Array.from({length:51},()=>[]);
    for (const id of players) if (scene.moves[id]) groups[scene.moves[id].value].push(id);
    for(let i=0;i<50;i++){
      const x=28+(i%10)*95, y=128+Math.floor(i/10)*110;
      const ids=groups[i+1], open=i<opened, solo=ids.length===1;
      const bg = !open?'#172c43':solo?'#483822':ids.length?'#442736':'#0b1525';
      const edge = !open?'#927751':solo?gold:ids.length?rose:'#26384d';
      box(x,y,86,98,bg,edge,9);
      box(x+5,y+5,76,88,null,edge+'55',6);
      text(serial(i+1),x+43,y+39,31,!open?white:solo?gold:ids.length?rose:'#64728a');
      if (open) text(solo ? name(ids[0]) : ids.length ? ids.length+'명 중복' : '—',x+43,y+74,16,edge,72);
      else star(x+43,y+74,7,gold);
    }
    if (opened>exposed && opened<=50 && groups[opened].length===1) chime(740);
    exposed=opened;
  }

  function territory() {
    const radius = elapsed*0.29;
    for (let i=1;i<10;i++) {
      c.fillStyle='#a5c1e12a';c.fillRect(i*100,0,1,700);c.fillRect(0,i*100,1000,1);
    }
    for (let i=0;i<124;i++) star((i*177)%1000,(i*137)%700,i%9?1.6:3.2,'#b8cbe678');
    if (!reveal) {
      for(const r of [90,125,180,270]) ring(500,280,r,null,'#aaa0ef52',1.3);
      star(500,280,59,gold);star(500,280,24,white);
      for (let j=0;j<3;j++) {
        const a=[2.2,4.2,5.9][j]+elapsed/4500, r=[90,125,180][j];
        star(500+r*Math.cos(a),280+r*Math.sin(a),13,mint);
      }
      box(263,477,474,88,'#0d1a2bef','#6277a7',44);
      text('모든 별은 마감 후에 공개됩니다',500,521,26,white);
      return;
    }
    const seen=new Set();
    for(const id of scene.order){
      const p=scene.moves[id], points=scene.cells[id];
      const key = p.x+','+p.y;
      if (seen.has(key)) continue;
      seen.add(key);
      c.save();
      c.beginPath(); c.arc(p.x,p.y,radius,0,tau); c.clip();
      c.beginPath(); for(const pt of points) c.lineTo(pt.x,pt.y); c.closePath();
      fill(ink(id)+'70',ink(id),2);
      c.restore();
      star(p.x,p.y,14,gold); star(p.x,p.y,7,white);
    }
    const labels=[];
    for(const id of scene.order) {
      const p=scene.moves[id];
      const x=Math.max(55,Math.min(945,p.x)),y=p.y>653?p.y-27:p.y+27;
      if(labels.some(pt=>Math.abs(pt.x-x)<98 && Math.abs(pt.y-y)<26)) continue;
      const shared=scene.order.filter(j=>scene.moves[j].x===p.x && scene.moves[j].y===p.y).length;
      text(shared>1 ? '공동 '+shared+'명' : name(id),x,y,19,white,96,4);
      labels.push({x,y});
    }
  }

  function dial() {
    const greed = kind==='GREED', burst=greed && reveal;
    const x=266, y=324, glow=burst?rose:gold;
    const angle=greed?elapsed/3200:0;
    ring(x,y,225,metal(x,y,225),gold,2);
    ring(x,y,214,'#10233a','#543725',5);
    for(let i=0;i<60;i++) ray(x,y,i%5?198:184,207,angle+i*tau/60,i%5?muted:glow,i%5?1.5:4);
    ring(x,y,168,burst?'#571f29':'#0c1b30',glow,2);
    if(greed){
      for (let i=0;i<8;i++) {
        const a=angle+i*tau/8;
        ring(x+155*Math.cos(a),y+155*Math.sin(a),6,glow);
      }
      if (burst) {
        const k = clamp(elapsed/1200);
        for(let j=0;j<52;j++) {
          const a=j*2.4,d=152+(j%9+1)*k*14;
          ray(x,y,d,d+28*(1-k),a,j%3?rose:gold,4);
        }
      }
    } else {
      ring(x,y,150,null,'#344e6b',2);
      star(x,y-105,15,gold);
      for (let i=0;i<12;i++) ring(x+165*Math.cos(i*tau/12),y+165*Math.sin(i*tau/12),4,gold);
    }
    const s=phase==='OPEN'?Math.min(15,elapsed/1000):0;
    text(greed?'VAULT   /   '+serial(round):'TARGET',x,y-64,21,glow);
    text(greed?(burst?'폭발':Math.floor(20*s+5*s*s)+'점'):'7.77',x,y,greed?60:86,burst?rose:white,260);
    text(greed?(burst?'획득 마감':'현재 금액'):'SECONDS',x,y+74,21,glow);
    text(greed?'탐욕의 대가':'시간의 지배자',x,605,35,gold);
    text(greed?'금고가 터지기 전에 획득하세요':'누르고 있다가 7.77초에 손을 떼세요',x,652,22,muted,475);
    const order=reveal?[...scene.order,...players.filter(id=>!scene.order.includes(id))]:players;
    const cols=Math.max(2,Math.ceil(Math.sqrt(n/6))), rows=Math.ceil(n/cols), w=460/cols, h=Math.min(86,595/rows);
    text(reveal ? (greed?'라운드 획득 점수':'목표와의 차이') : (greed?'금액 확보 현황':'측정 현황'),748,52,27,gold);
    if (reveal && !greed) exposed=Math.floor(clamp(elapsed/4700)*n);
    order.forEach((id,i)=>{
      const cx=518+w*(i%cols), cy=90+h*Math.floor(i/cols), ok=answered.has(id);
      const shown=reveal&&(greed||i>=n-exposed);
      const top=shown && !greed && i<limit && ok;
      const tint=top?gold:ok?mint:muted;
      const val=greed?(scene.moves[id]?.value ?? 0)+'점' : ok?(scores[id]/1000).toFixed(3)+'초':'—';
      box(cx,cy,w-7,h-5,top?'#463921':ok?'#163a42':'#15263a',top?gold:ok?'#438476':'#2e425a',6);
      if (reveal && !shown) {
        text('✦',cx+w*0.46,cy+h*0.45,Math.min(20,h*0.48),gold);
        return;
      }
      text(name(id),cx+w*0.46,cy+h*(shown||greed&&ok?0.27:0.44),Math.min(18,h*0.39),white,w-16);
      if (shown||greed&&ok) text(val,cx+w*0.46,cy+h*0.65,Math.min(16,h*0.33),tint,w-13);
      else if (ok) ring(cx+w-18,cy+h*0.43,3.6,mint);
    });
  }

  function metric(id) {
    const score=scores[id];
    switch(kind) {
      case 'STRIKE': return (score/1000).toFixed(1);
      case 'UNIQUE': return score+'번';
      case 'STOPWATCH': return (score/1000).toFixed(3)+'초';
      case 'TERRITORY': return (score/10000).toFixed(2)+'%';
      default: return score+'점';
    }
  }
  function leaders() {
    if (!reveal) return [];
    if (kind==='UNIQUE') return scene.order.filter(id=>scores[id]<=exposed);
    if (kind==='STOPWATCH') return scene.order.slice(Math.max(0,n-exposed));
    if (kind==='STRIKE' && elapsed<6000 || kind==='TERRITORY' && elapsed<2650) return [];
    return scene.order;
  }
  function panel() {
    const ready = phase==='READY', open = phase==='OPEN';
    const left = Math.max(0,scene.durationMs-elapsed);
    const second = Math.ceil(left/1000);
    const order = ui.competition ? [] : leaders().slice(0,5);
    const hideClock = open && (kind==='GREED' || kind==='STOPWATCH');
    const key=[round,phase,hideClock?0:second,answered.size,order[0],order.length,scene.retry].join('/');
    if (key===panelKey) return;
    panelKey=key;
    const retry=scene.retry;
    const caption = 'ROUND '+serial(round)+(kind==='GREED'?' / 03':'');
    const status = ready?'시작 준비':hideClock?(kind==='GREED'?'획득 인원':'측정 완료'):open?'입력 접수 중':retry?'인원 부족 · 재도전':
      kind==='STRIKE'&&elapsed<6000?'구슬 이동 중':kind==='GREED'?'금고 폭발':'결과 공개';
    ui.status(caption,status,caption+' · '+status+(open?' '+answered.size+'/'+n+'명':''));
    const clock = open ? challengeClock(left) : serial(second);
    ui.progress(hideClock ? String(answered.size) : reveal ? '✦' : clock,
      hideClock ? answered.size/n : left/scene.durationMs);
    const unit = kind==='GREED'?'획득 완료':'응답 완료';
    if (hideClock) ui.totals(kind==='GREED'?'미획득':'미제출',n-answered.size+'명','참가 인원',n+'명');
    else ui.totals(unit,answered.size+'명',reveal?'순위 대상':'참가 인원',(reveal?scene.order.length:n)+'명');
    const metricTitle={STRIKE:'중앙 거리',UNIQUE:'단독 선택',STOPWATCH:'시간 오차',TERRITORY:'영토 비율',GREED:'누적 점수'}[kind];
    if (order.length && !retry) {
      log.innerHTML=`<b>${metricTitle}　·　순위</b><ul class="lot-ranked">${order.map(id=>
        `<li style="--ball:${ink(id)}"><strong>${metric(id)}</strong>${scene.order.indexOf(id)+1}위　${esc(name(id))}</li>`).join('')}</ul>`;
    } else {
      const tip = retry ? '당첨 인원보다 유효한 응답이 적어 다시 진행합니다.' :
        reveal && greed && round < 3 ? '이번 판까지 확보한 점수는 다음 판으로 이어집니다.' :
        reveal ? (kind==='UNIQUE' && exposed===50 && !scene.order.length ? '단독 선택이 없습니다.' : '잠시 후 순위를 공개합니다.') : ui.competition ? prizeRules[kind] : leadIn[kind];
      log.innerHTML=`<b>${reveal?'결과 확인':'참여 방법'}</b><p>${tip}</p>`;
    }
  }

  function paint(now) {
    elapsed = phase==='WAIT' ? 0 : Math.max(0,now-origin);
    c.clearRect(0,0,1000,700);
    if(kind==='STRIKE') strike();
    else if(kind==='TERRITORY') territory();
    else if(kind==='UNIQUE') digits();
    else dial();
    if(phase!=='WAIT' && phase!=='DONE') panel();
  }
  function animate(now) {
    if(now-last>=30) { paint(now); last=now; }
    if(now-origin<scene.durationMs) raf=requestAnimationFrame(animate);
  }
  paint(0);
  return {
    update(board) {
      const changed = phase!==board.phase || round!==board.round;
      phase = board.phase;
      round = board.round;
      scene = board.challenge;
      players = board.players;
      scores = board.positions;
      answered = new Set(scene.answered);
      reveal = phase==='REVEAL' || phase==='DONE';
      if (changed) {
        exposed=0;
        if (phase==='OPEN') chime(660);
        if (phase==='REVEAL') chime(kind==='GREED'?98:520);
      }
      const now=performance.now();
      origin=now-scene.durationMs+board.remainingMs;
      cancelAnimationFrame(raf);
      paint(now);
      if(phase!=='DONE' && (reveal || kind==='GREED' || kind==='TERRITORY')) raf=requestAnimationFrame(animate);
    },
    destroy() { cancelAnimationFrame(raf); },
  };
}
