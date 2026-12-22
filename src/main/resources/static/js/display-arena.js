import { TailGame, EscapeGame, CrownGame, escapeTrack as track, width, height } from '../luck/arena-games.js';
import { esc } from './poll.js';
import { serial } from './draw-shared.js';

const tau = Math.PI * 2;
const gold = '#ffdc8b', mint = '#70ffe1';
const games = { TAIL: TailGame, ESCAPE: EscapeGame, CROWN: CrownGame };
const scale = 1.5;

function layer(w, h) {
  const canvas = document.createElement('canvas');
  canvas.width = Math.ceil(w * scale);
  canvas.height = Math.ceil(h * scale);
  const ctx = canvas.getContext('2d');
  ctx.scale(scale, scale);
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.lineJoin = 'round';
  ctx.lineCap = 'round';
  return ctx;
}

function circle(c, x, y, radius, fill, stroke, line = 1) {
  c.beginPath();
  c.arc(x, y, radius, 0, tau);
  if (fill) { c.fillStyle = fill; c.fill(); }
  if (stroke) { c.lineWidth = line; c.strokeStyle = stroke; c.stroke(); }
}

function bevel(c, x, y, w, h, hot = false) {
  const vertical = h > w;
  const g = c.createLinearGradient(x, y, vertical ? x+w : x, vertical ? y : y+h);
  const colors = hot ? ['#ffffff','#8ffae6','#2ea295','#93fff0'] : ['#ffebad','#ca8b45','#80502d','#f3c586'];
  colors.forEach((color,i) => g.addColorStop([0,0.32,0.88,1][i],color));
  c.fillStyle = '#000919aa';
  c.fillRect(x+1,y+5,w,h);
  c.fillStyle = g;
  c.fillRect(x,y,w,h);
}

function star(c, x, y, r, points) {
  c.beginPath();
  for (let i=0; i<points*2; i++) {
    const a = i*Math.PI/points, d = i%2 ? r*0.4 : r;
    c.lineTo(x + Math.sin(a)*d,y - Math.cos(a)*d);
  }
  c.closePath();
  c.strokeStyle = '#79411d';
  c.lineWidth = 2;
  c.stroke();
  c.fillStyle = gold;
  c.fill();
}

// Paint the fixed table, glass marbles and name plates only once.
function table(game) {
  const c = layer(width,height);
  const g = c.createRadialGradient(500,300,15,500,360,593);
  g.addColorStop(0, game.players ? '#263451' : game.bumpers ? '#2b294e' : '#1c3c50');
  g.addColorStop(1,'#080e20');
  c.fillStyle = g;
  c.fillRect(0,0,width,height);
  for (let y=40;y<700;y+=32) for (let x=36;x<980;x+=32) circle(c,x,y,1,'#e3efff25');
  if (game.walls) {
    escapeTable(c);
    return c.canvas;
  }
  for (const radius of [100,110,235,315]) circle(c,500,360,radius,null,'#cdb1792e');
  star(c,500,360,12,4);
  c.globalAlpha = 0.15;
  c.fillStyle = gold;
  c.fillRect(18,359,964,2);
  c.fillRect(499,18,2,684);
  c.globalAlpha = 1;
  for (const b of game.bumpers ?? []) {
    const { x, y, r } = b;
    circle(c,x,y+6,r,'#020917');
    circle(c,x,y,r,'#905928',gold,2);
    circle(c,x,y-1,r-6,'#152037','#ffcd7b',2);
    circle(c,x,y-1,r-13,'#28304b','#9a7547');
    star(c,x,y-1,27,4);
  }
  bevel(c,4,4,992,14);
  bevel(c,4,18,14,684);
  bevel(c,982,18,14,684);
  bevel(c,4,702,992,14);
  for (const x of [12,988]) for (const y of [12,708]) {
    circle(c,x,y,10,'#714224','#ffe8b9');
    circle(c,x,y-1,6,'#e1a858','#ffe1a0');
    circle(c,x-1,y-3,2,'#fff8da');
  }
  return c.canvas;
}

function marble(ink) {
  const c = layer(64,64);
  const g = c.createRadialGradient(23,18,1,31,32,25);
  g.addColorStop(0,'#ffffff');
  g.addColorStop(0.36,ink);
  g.addColorStop(0.72,ink);
  g.addColorStop(1,'#102039');
  circle(c,32,37,25,'#020817a8');
  circle(c,32,32,24,g,ink,2);
  circle(c,24,17,4,'#ffffffc9');
  circle(c,32,15,1.6,'#fff');
  return c.canvas;
}

function plate(name, font) {
  const c = layer(66,32);
  const suffix = name.match(/^(.+) \(([^()]+)\)$/);
  function line(text,y,size) {
    c.font = '800 ' + size + 'px ' + font;
    c.strokeStyle = '#071021';
    c.lineWidth = size/4;
    c.fillStyle = '#fff';
    c.strokeText(text,33,y,51);
    c.fillText(text,33,y,51);
  }
  if (suffix) {
    line(suffix[1],10,15);
    line(suffix[2],24,12);
  } else line(name,17,18);
  return c.canvas;
}

function crownBadge() {
  const c = layer(86,62);
  const shine = c.createRadialGradient(43,31,4,43,31,31);
  shine.addColorStop(0,'#ffbc18');
  shine.addColorStop(1,'#ff921000');
  c.fillStyle = shine;
  c.fillRect(0,0,86,62);
  const g = c.createLinearGradient(26,15,60,45);
  g.addColorStop(0,'#f78a0a');
  g.addColorStop(0.38,'#fff392');
  g.addColorStop(0.7,'#ffa412');
  g.addColorStop(1,'#fff');
  c.beginPath();
  for (const [x,y] of [[27,41],[22,18],[34,28],[43,13],[52,28],[64,18],[59,41]]) c.lineTo(x,y);
  c.closePath();
  c.fillStyle = g;
  c.strokeStyle = '#643003';
  c.lineWidth = 4;
  c.stroke();
  c.fill();
  c.strokeStyle = '#fff1a5';
  c.lineWidth = 1.5;
  c.stroke();
  c.fillRect(27,44,32,3);
  for (const [x,y] of [[22,18],[43,13],[64,18]]) circle(c,x,y,3,'#fff7ba','#dca430');
  circle(c,43,33,4,'#e53962','#fff1bc',1.5);
  return c.canvas;
}

// The outlet and the direction dials stay put. The drawing and collision solver
// use the same centre, rails, rotation and finish line.
function escapeTable(c) {
  const {x,y,radius:r,gate,finish} = track;
  const gap = Math.asin(gate/r), lip=y+Math.sqrt(r*r-gate*gate);
  const a=Math.PI/2+gap, b=Math.PI*2.5-gap;
  circle(c,x,y,r+13,'#0b192a');
  const floor = c.createRadialGradient(x,y,14,x,y,r);
  floor.addColorStop(0,'#284662'); floor.addColorStop(0.65,'#132b42'); floor.addColorStop(1,'#081e2b');
  circle(c,x,y,r,floor);
  for (const d of [151,208,265]) {
    circle(c,x,y,d-10,null,'#85afd12e');
    circle(c,x,y,d+10,null,'#85afd12e');
  }
  for (let i=0;i<96;i++) {
    const t=i*tau/96;
    for (const d of [179,236,293]) circle(c,x+d*Math.sin(t),y+d*Math.cos(t),i%4?1:2,'#eaffe738');
  }
  for (const [offset,thickness,ink] of [[9,13,'#080e19'],[6,11,'#905828'],[5,7,'#e3b46d'],[1,2,'#fff0b5'],[13,1,'#e5c58b']]) {
    c.strokeStyle=ink; c.lineWidth=thickness;
    c.beginPath(); c.arc(x,y,r+offset,a,b); c.stroke();
  }
  for (let i=0; i<60; i++) {
    const t = i*tau/60;
    if (Math.abs(t-Math.PI/2)<gap) continue;
    circle(c,x+(r+6)*Math.cos(t),y+(r+6)*Math.sin(t),i%5?1.6:4,'#714825',i%5?null:'#fff0b8');
  }
  const glow=c.createLinearGradient(0,lip-45,0,height);
  glow.addColorStop(0,'#50ffd100'); glow.addColorStop(1,'#44f6d885');
  c.fillStyle=glow;
  c.fillRect(x-gate,lip-45,gate*2,height-lip+45);
  for (const u of [x-gate-10,x+gate]) bevel(c,u,lip-2,10,height-lip+2,true);
  c.fillStyle='#07222c'; c.fillRect(x-gate,finish-5,gate*2,10);
  c.fillStyle=mint;
  for (let i=0;i<20;i++) c.fillRect(x-gate+i*gate/10,finish-5+i%2*5,gate/10,5);
  c.font='bold 19px sans-serif';
  for (const side of [-1,1]) {
    const dial = x+side*405, accent=side<0?gold:mint;
    c.fillStyle=accent;
    c.fillText(side<0?'현재 회전':'다음 회전',dial,y-81);
    circle(c,dial,y,55,'#0d1b2e',accent+'70',2);
    circle(c,dial,y,48,'#102239',accent+'42');
    for (let i=-3;i<=3;i++) circle(c,dial+i*11,y-120,i?1.5:3,accent+'93');
    for (let i=0;i<4;i++) {
      c.strokeStyle='#bd995f50'; c.lineWidth=1.2;
      c.beginPath();
      c.moveTo(dial+side*(38+i*9),y-110);
      c.lineTo(dial+side*(38+i*9),104);
      c.lineTo(x+side*(260+i*9),36);
      c.stroke();
    }
  }
  c.fillStyle=mint; c.font='bold 20px sans-serif';
  c.fillText('탈출선  ▶',373,finish);
  c.fillText('◀  FINISH',628,finish);
}

function direction(c, x, speed, ink, progress) {
  const y=track.y;
  c.save();
  c.translate(x,y);
  if (speed<0) c.scale(-1,1);
  c.lineWidth=6; c.strokeStyle=ink;
  c.beginPath(); c.arc(0,0,27,0.48,Math.PI*1.92); c.stroke();
  c.beginPath(); c.moveTo(15,-13); c.lineTo(27,0); c.lineTo(36,-16); c.stroke();
  if (progress!=null) {
    c.lineWidth=3;
    c.beginPath(); c.arc(0,0,55,-Math.PI/2,tau*progress-Math.PI/2); c.stroke();
  }
  c.restore();
  c.fillStyle=ink; c.font='700 19px sans-serif';
  c.fillText(speed<0?'반시계 방향':'시계 방향',x,y+83);
}

function drawMaze(c,game) {
  direction(c,95,game.omega || game.spin,gold,1-game.frame%150/150);
  direction(c,905,game.upcoming,mint);
  c.save();
  c.translate(track.x,track.y);
  c.rotate(game.angle);
  const brass = new Path2D(), opening = new Path2D();
  for (const {points,until} of game.walls) {
    const path = until-game.time<1.6 ? opening : brass;
    path.moveTo(...points[0]);
    for (let i=1;i<points.length;i++) path.lineTo(...points[i]);
  }
  function stroke(path,line,ink) {
    c.lineWidth=line; c.strokeStyle=ink; c.stroke(path);
  }
  for (const path of [brass,opening]) {
    const hot=path===opening;
    c.save(); c.translate(2,4); stroke(path,track.rail*2+4,'#020917ae'); c.restore();
    stroke(path,track.rail*2+1,hot?'#00746d':'#8c5228');
    stroke(path,track.rail*2-2,hot?'#44d7c8':'#dfaa5c');
    c.save(); c.translate(-1,-2);
    stroke(path,2.5,hot?'#d2ffed':'#ffedaf'); c.restore();
  }
  if (game.nextRemoval-game.time<1.6) stroke(opening,17,'rgba(91,255,219,'+(0.21+Math.sin(game.time*14)*0.16)+')');
  c.restore();
}

// The projector owns one simulation. No positions or frame updates go to the server.
export function mountArena(ui) {
  const { field, seats, color, limit, testGame } = ui;
  const game = new games[testGame](seats.length,limit);
  const c = layer(width,height);
  c.canvas.className = 'lot-arena';
  field.append(c.canvas);
  const background = table(game);
  const sprites = new Map();
  const font = getComputedStyle(field).fontFamily;
  const labels = seats.map(p => plate(p.label,font));
  const badge = game.bumpers && crownBadge();
  const r = game.r;
  let raf, started, displayed, lastChime = -1, flashes = [];

  function orb(p, ink, radius = r) {
    if (!sprites.has(ink)) sprites.set(ink,marble(ink));
    const size = radius * 64/25;
    c.drawImage(sprites.get(ink),p.x-size/2,p.y-size/2,size,size);
    if (p.id == null) return;
    const w = Math.min(58, radius*2.38);
    const x = Math.max(w/2,Math.min(width-w/2,p.x));
    const h = Math.min(32,radius*(game.walls ? 2 : 1.68));
    c.drawImage(labels[p.id], x-w/2, p.y-h/2, w, h);
  }

  function tails() {
    for (const {body, tail} of game.players) {
      const ink = color(body.id);
      c.strokeStyle = ink;
      c.lineWidth = game.tailR*0.55;
      c.beginPath();
      let prev = body;
      for (const p of tail) {
        if (!p.joining) {
          c.moveTo(prev.x,prev.y);
          c.lineTo(p.x,p.y);
        }
        prev = p;
      }
      c.stroke();
      for (const p of tail) {
        c.globalAlpha = p.joining ? 0.55 : 1;
        orb(p,ink,game.tailR);
      }
      c.globalAlpha = 1;
    }
    // Draw every independent body on top of the smaller beads.
    for (const body of game.balls) {
      orb(body,color(body.id));
      circle(c,body.x,body.y,r+1,null,'#ffefbf',1.6);
    }
  }

  function crowns() {
    for (const p of game.balls) if (!p.crown) orb(p,color(p.id));
    for (const p of game.balls) {
      if (!p.crown) continue;
      const {x,y,vx,vy} = p;
      const trail = c.createLinearGradient(x,y,x-vx*0.48,y-vy*0.48);
      trail.addColorStop(0, '#ffc64cb0');
      trail.addColorStop(1, '#ffc64c00');
      c.strokeStyle = trail;
      c.lineWidth = r;
      c.beginPath();
      c.moveTo(x,y);
      c.lineTo(x-vx*0.48,y-vy*0.48);
      c.stroke();
      circle(c,x,y,r+7,'#e5893a44',gold,2.5);
      if (game.frame < p.protectedUntil) {
        c.beginPath();
        c.arc(x,y,r+12,-Math.PI/2,tau*(p.protectedUntil-game.frame)/60-Math.PI/2);
        c.strokeStyle = mint;
        c.lineWidth = 4;
        c.stroke();
      }
      orb(p,'#ffb023',r+3);
      c.drawImage(badge,x-43,y-r-50,86,62);
    }
  }

  function paint(events) {
    c.drawImage(background,0,0,width,height);
    if (game.players) tails();
    else if (game.bumpers) crowns();
    else {
      drawMaze(c,game);
      for (const p of game.balls) orb(p,color(p.id));
    }
    flashes = flashes.concat(events).filter(e => game.time-e.at < 0.6);
    for (const e of flashes) {
      const k = (game.time-e.at)/0.6;
      c.globalAlpha = 1-k;
      const out = e.type === 'out';
      const ink = out ? '#ff938e' : e.type === 'escape' ? mint : gold;
      if (e.type === 'escape' && e === flashes.at(-1))
        orb({id:e.id,x:e.x,y:track.finish+k*45},color(e.id));
      circle(c,e.x,e.y,r+5+k*(out ? 12 : 35),null,ink,2.5);
      if (e.type === 'cut' || out) {
        const label = out ? '탈락' : '+' + e.amount;
        const x = Math.max(46,Math.min(width-46,e.x));
        const y = Math.max(30,e.y-(out ? 0 : r+12)-26*k);
        c.font = 'bold 19px sans-serif';
        c.strokeStyle = '#081327';
        c.lineWidth = 4;
        c.strokeText(label,x,y);
        c.fillStyle = ink;
        c.fillText(label,x,y);
      }
    }
    c.globalAlpha = 1;
  }

  function panel(running) {
    const second = game.walls ? Math.floor(game.time) : game.players ? null : Math.max(0,Math.ceil(game.duration-game.time));
    const key = [second, game.turn, game.changes, game.transfers, game.winners.length, running].join('/');
    if (key === displayed) return;
    displayed = key;
    if (game.players) {
      const alive = game.players.length;
      const ranking = game.ranking().slice(0,5);
      ui.progress(String(alive), (alive-limit)/(game.count-limit));
      ui.totals('탈락 인원',game.count-alive+'명','가장 긴 꼬리',ranking[0].tail.length+'개');
      if (!running) return;
      ui.status('SURVIVORS','생존 인원',alive+'명 생존');
      ui.log.innerHTML = `<b>실시간 순위　·　꼬리 개수</b><ul class="lot-ranked">${ranking.map(({body,tail},i) =>
        `<li style="--ball:${color(body.id)}"><strong>${tail.length}개</strong>${i+1}위　${esc(seats[body.id].label)}</li>`
      ).join('')}</ul>`;
      return;
    }
    if (game.walls) {
      const n = game.winners.length;
      ui.progress(String(n), n/limit);
      ui.totals('미로 안',game.balls.length+'명','경과 시간',second+'초');
      if (!running) return;
      ui.status('ESCAPED','탈출 성공','탈출 성공 '+n+' / '+limit+'명');
      if (n) ui.log.innerHTML = `<b>${n>5?'최근 탈출 기록':'탈출 순서'}</b><ul class="lot-ranked">${game.winners.slice(-5).map((id,i) => {
        const rank = Math.max(0,n-5)+i;
        return `<li style="--ball:${color(id)}"><strong>${game.times[rank].toFixed(2)}초</strong>${rank+1}위　${esc(seats[id].label)}</li>`;
      }).join('')}</ul>`;
      return;
    }
    ui.progress(serial(second), second/game.duration);
    field.parentElement.querySelector('.collapse-pulse').classList.toggle('warning',second <= 5);
    ui.totals('왕관',limit+'개','주인 교체',game.transfers+'회');
    if (!running) return;
    ui.status('CROWN',second <= 5 ? '마지막 쟁탈전' : '왕관 쟁탈 중');
    ui.list('현재 왕관 보유자',game.owners().map(p => p.id));
  }

  function step(now) {
    const events = game.advance((now-started)/1000);
    paint(events);
    panel(true);
    if (game.finished) { ui.finish(game.winners); return; }
    if (events.length && game.time-lastChime > 0.36) {
      ui.chime(game.walls ? 784 : game.players ? 440 : 660);
      lastChime = game.time;
    }
    raf = requestAnimationFrame(step);
  }

  paint([]);
  panel(false);
  return {
    start() {
      started = performance.now();
      raf = requestAnimationFrame(step);
    },
    finishTail() {
      if (!game.players || game.finished) return;
      // Freeze the ranking that was just painted on the projector.
      cancelAnimationFrame(raf);
      ui.finish(game.finish());
    },
    destroy() { cancelAnimationFrame(raf); },
  };
}
