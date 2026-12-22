import { capacity } from './collapse.js';

export const width = 1000, height = 720;
const edge = 18, bottom = height - edge, hz = 60, tau = 2 * Math.PI;
const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));

function shuffle(values, random) {
  for (let i = values.length - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1));
    [values[i], values[j]] = [values[j], values[i]];
  }
  return values;
}

// All motion and contacts run at fixed 1/60 s intervals, independent of projector frame rate.
class Arena {
  constructor(count, limit, random) {
    if (!Number.isInteger(count) || count < 2 || count > capacity ||
        !Number.isInteger(limit) || limit < 1 || limit >= count) throw new RangeError('추첨 인원을 확인하세요.');
    this.count = count;
    this.limit = limit;
    this.random = random;
    this.frame = 0;
    this.winners = [];
    this.events = [];
  }

  get time() { return this.frame / hz; }
  get finished() { return this.winners.length === this.limit; }

  spawn(radius, top, end, blocked = () => false) {
    // Shuffle seats separately from names, leaving every starting circle clear of walls and neighbours.
    const ids = shuffle(Array.from({ length: this.count }, (_, i) => i), this.random);
    for (let r = radius; r > 0; r--) {
      const cells = [];
      for (let y = top + r; y <= end - r; y += 2*r + 3) {
        for (let x = edge + r; x <= width - edge - r; x += 2*r + 3) {
          if (!blocked(x, y, r)) cells.push({ x, y });
        }
      }
      if (cells.length < this.count) continue;
      this.r = r;
      shuffle(cells, this.random);
      this.balls = ids.map((id, i) => ({ ...cells[i], id, vx: 0, vy: 0 }));
      return;
    }
    throw new RangeError('구슬을 배치할 수 없습니다.');
  }

  emit(type, p, amount = 1) {
    this.events.push({ type, id: p.id, x: p.x, y: p.y, amount, at: this.time });
  }

  advance(seconds) {
    this.events = [];
    const target = Math.floor(seconds * hz);
    while (this.frame < target && !this.finished) {
      this.frame++;
      this.step();
    }
    return this.events;
  }
}

// Separate equal-mass circles, then exchange only their approaching normal velocities.
function contacts(balls, r, restitution, onContact) {
  const gap = r * 2;
  for (let i = 0; i < balls.length; i++) {
    const a = balls[i];
    for (let j = i + 1; j < balls.length; j++) {
      const b = balls[j];
      const dx = b.x - a.x;
      if (Math.abs(dx) >= gap) continue;
      const dy = b.y - a.y, d2 = dx*dx + dy*dy;
      if (d2 >= gap*gap) continue;
      const d = Math.sqrt(d2);
      const nx = d ? dx/d : 1, ny = d ? dy/d : 0;
      const shift = (gap - d) / 2;
      a.x -= nx * shift;
      a.y -= ny * shift;
      b.x += nx * shift;
      b.y += ny * shift;
      const approach = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny;
      if (approach <= 0) continue;
      const impulse = approach * (1 + restitution) / 2;
      a.vx -= nx * impulse;
      a.vy -= ny * impulse;
      b.vx += nx * impulse;
      b.vy += ny * impulse;
      onContact?.(a, b);
    }
  }
}

function borders(p, r, top, canExit, bounce) {
  if (p.x < edge + r) { p.x = edge + r; p.vx = Math.abs(p.vx) * bounce; }
  if (p.x > width-edge-r) { p.x = width-edge-r; p.vx = -Math.abs(p.vx) * bounce; }
  if (p.y < top+r) { p.y = top+r; p.vy = Math.abs(p.vy) * bounce; }
  if (p.y > bottom-r && !canExit) { p.y = bottom-r; p.vy = -Math.abs(p.vy) * bounce; }
}

export class CrownGame extends Arena {
  constructor(count, limit, random = Math.random) {
    super(count, limit, random);
    this.duration = 40;
    this.transfers = 0;
    this.bumpers = [{x:310,y:454,r:54}, {x:690,y:266,r:54}];
    this.spawn(21, edge + 25, bottom, (x,y,r) =>
      this.bumpers.some(b => Math.hypot(x-b.x,y-b.y) <= b.r+r));
    this.balls.forEach((p, i) => {
      const angle = random() * tau;
      p.speed = 125 + random()*34;
      p.vx = p.speed * Math.cos(angle);
      p.vy = p.speed * Math.sin(angle);
      p.curve = random() * 1.2 - 0.6;
      p.crown = i < limit;
      p.protectedUntil = p.crown ? hz : 0;
    });
    this.onContact = (a,b) => {
      if (a.crown === b.crown) return;
      const [from, to] = a.crown ? [a,b] : [b,a];
      if (this.frame < from.protectedUntil) return;
      from.crown = false;
      to.crown = true;
      to.protectedUntil = this.frame + hz;
      this.transfers++;
      this.emit('steal', to);
    };
  }

  owners() {
    return this.balls.filter(p => p.crown).sort((a,b) => b.protectedUntil - a.protectedUntil);
  }

  step() {
    for (const p of this.balls) {
      const angle = Math.atan2(p.vy, p.vx) + p.curve / hz;
      const speed = Math.hypot(p.vx,p.vy) * 0.95 + p.speed * 0.05;
      p.vx = Math.cos(angle)*speed;
      p.vy = Math.sin(angle)*speed;
      p.x += p.vx/hz;
      p.y += p.vy/hz;
      for (const b of this.bumpers) {
        const dx = p.x - b.x, dy = p.y - b.y;
        if (dx*dx + dy*dy >= (b.r + this.r)**2) continue;
        const d = Math.hypot(dx,dy) || 1;
        const nx = dx/d, ny = dy/d;
        p.x = b.x + nx*(this.r+b.r);
        p.y = b.y + ny*(this.r+b.r);
        const v = 2 * Math.min(0, p.vx*nx + p.vy*ny);
        p.vx -= v*nx;
        p.vy -= v*ny;
      }
    }
    contacts(this.balls, this.r, 1, this.onContact);
    for (const p of this.balls) borders(p, this.r, edge+25, false, 1);
    if (this.frame === this.duration * hz) this.winners = this.owners().map(p => p.id);
  }
}

// A rotating brass maze inside a stationary bowl. Coordinates for the rails are
// relative to the axle. Ball positions, gravity and the finish line stay in screen space.
export const escapeTrack = { x:500, y:340, radius:322, gate:53, finish:694, rail:5 };
const track = escapeTrack;
const radians = d => d * Math.PI/180;
const polar = (r,a) => [r*Math.cos(radians(a)),r*Math.sin(radians(a))];

function mazeRails() {
  const rails = [];
  function rail(until, ...points) {
    const segments = [];
    for (let i=1; i<points.length; i++) {
      const [x,y] = points[i-1], [endX,endY] = points[i];
      const dx=endX-x, dy=endY-y;
      segments.push({ x,y,dx,dy, inv:1/(dx*dx+dy*dy) });
    }
    rails.push({points,segments,until});
  }
  // Stagger the passages. The short mint sections retract first, opening
  // alternate routes if the marbles have not reached the exit yet.
  function arc(r, a, b, until) {
    const n = Math.ceil((b-a)/9);
    rail(until,...Array.from({length:n+1},(_,i)=>polar(r,a+(b-a)*i/n)));
  }
  arc(151, 14, 78, 41); arc(151, 78, 105, 18);
  arc(151, 134, 232, 44); arc(151, 260, 306, 42); arc(151, 306, 346, 23);
  arc(208, 65, 119, 43); arc(208, 119, 141, 25); arc(208, 141, 202, 47);
  arc(208, 229, 290, 45); arc(208, 290, 311, 30); arc(208, 311, 404, 46);
  arc(265, -71, 20, 48); arc(265, 20, 38, 33); arc(265, 38, 103, 51);
  arc(265, 103, 121, 39); arc(265, 121, 205, 49);
  arc(265, 205, 223, 29); arc(265, 223, 274, 52);
  // Paddles carry marbles up and over. The inner forks scatter the starting pack.
  for (const [r,angles] of [[151,[35,161,212,276]], [208,[6,78,162,184,332]]]) {
    angles.forEach((a,i)=>rail(28+i*3,polar(r,a),polar(r+57,a)));
  }
  rail(27,[-108,-105],[-108,-48],[-53,-48]);
  rail(34,[-45,-143],[-45,-94],[13,-94]);
  rail(32,[69,-134],[69,-55],[132,-55]);
  rail(26,[-7,-46],[-7,5],[58,5]);
  rail(36,[-150,4],[-63,4],[-63,63]);
  rail(37,[124,-2],[124,53],[54,53],[54,100]);
  rail(33,[-128,80],[-116,80]);
  rail(35,[-77,128],[-77,111],[-5,111],[-5,59]);
  return rails;
}

// A rounded rail strikes a ball at the rail's local tangential velocity.
// Resolve in board coordinates to use the same paths for contacts and painting.
function hitMaze(p, game) {
  const dx = p.x-track.x, dy = p.y-track.y;
  const {cos,sin,omega,segments} = game;
  let x = cos*dx+sin*dy, y = cos*dy-sin*dx;
  let vx = cos*p.vx+sin*p.vy, vy = cos*p.vy-sin*p.vx;
  const gap = game.r + track.rail;
  let touched = false;
  for (const w of segments) {
    if (x<w.left || x>w.right || y<w.top || y>w.bottom) continue;
    const t = clamp(((x-w.x)*w.dx + (y-w.y)*w.dy)*w.inv,0,1);
    const nx = x - (w.x + t*w.dx), ny = y - (w.y + t*w.dy);
    const d2 = nx*nx+ny*ny;
    if (d2>=gap*gap || d2===0) continue;
    const correction = gap/Math.sqrt(d2)-1;
    x += nx*correction; y += ny*correction;
    const impulse = 1.31*Math.min(0,(vx+omega*y)*nx+(vy-omega*x)*ny)/d2;
    vx -= nx*impulse; vy -= ny*impulse;
    touched = true;
  }
  if (touched) {
    p.x = track.x+cos*x-sin*y; p.y = track.y+sin*x+cos*y;
    p.vx = cos*vx-sin*vy; p.vy = sin*vx+cos*vy;
  }
}

function bowl(p,r) {
  const dx=p.x-track.x, dy=p.y-track.y;
  const lip = Math.sqrt(track.radius**2-track.gate**2);
  if (dy>=lip && Math.abs(dx)<=track.gate) {
    // The rails continue down the sides of the open chute.
    const room = track.gate-r;
    if (Math.abs(dx)>room) {
      p.x=track.x+Math.sign(dx)*room;
      p.vx=-Math.sign(dx)*Math.abs(p.vx)*0.25;
    }
    return;
  }
  const bound = track.radius-r, d2 = dx*dx + dy*dy;
  if (d2 <= bound*bound || (dy>0 && Math.abs(dx)<=track.gate-r)) return;
  const d=Math.sqrt(d2), nx=dx/d, ny=dy/d;
  p.x = track.x+nx*bound; p.y = track.y+ny*bound;
  const hit = 1.36*Math.max(0, nx*p.vx+ny*p.vy);
  p.vx -= hit*nx; p.vy -= hit*ny;
}

export class EscapeGame extends Arena {
  constructor(count, limit, random = Math.random) {
    super(count,limit,random);
    this.angle = this.omega = this.turn = 0;
    this.times = [];
    this.walls = mazeRails();
    this.segments = this.walls.flatMap(w=>w.segments);
    // Start inside the two outer obstacles. Never put a marble in the exit lane.
    this.seedMarbles();
    const gap=this.r+track.rail;
    for (const w of this.segments) {
      w.left = w.x+Math.min(0,w.dx)-gap; w.right = w.x+Math.max(0,w.dx)+gap;
      w.top = w.y+Math.min(0,w.dy)-gap; w.bottom = w.y+Math.max(0,w.dy)+gap;
    }
    this.nextRemoval = Math.min(...this.walls.map(w=>w.until));
    this.spin = 0.34+this.random()*0.32;
    this.upcoming = this.nextSpeed();
  }

  seedMarbles() {
    // The two inner tracks share the starting grid. Sample the circular lane
    // along its centre so the nameplates can stay large at about 40 players.
    for (let r=19; r>0; r--) {
      const spaces = [], gap = r+track.rail+1;
      const add = (x,y)=>{
        if (this.segments.some(w=>{
          const t=clamp(((x-w.x)*w.dx+(y-w.y)*w.dy)*w.inv,0,1);
          return (x-w.x-t*w.dx)**2+(y-w.y-t*w.dy)**2 < gap*gap;
        })) return;
        spaces.push({x:x+track.x,y:y+track.y});
      };
      const d=2*r+2;
      const n=Math.floor(Math.PI / Math.asin(d/359));
      for (let i=0;i<n;i++) add(...polar(179.5,i*360/n));
      for (let row=-9;row<=9;row++) {
        const y=row*d*0.87;
        for (let col=-9;col<=9;col++) {
          const x=(col+(row%2)/2)*d;
          if (x*x+y*y <= (151-gap)**2) add(x,y);
        }
      }
      if (spaces.length < this.count) continue;
      this.r=r;
      this.balls=shuffle(spaces,this.random).slice(0,this.count).map((p,id)=>({...p,id,vx:0,vy:0}));
      shuffle(this.balls,this.random);
      return;
    }
    throw new RangeError('구슬을 배치할 수 없습니다.');
  }

  nextSpeed() {
    const sign = Math.sign(this.spin)*(this.random()<0.57 ? -1 : 1);
    return sign*(0.34+this.random()*0.32);
  }

  step() {
    if (this.frame%150===0) {
      this.turn++;
      this.spin = this.upcoming;
      this.upcoming = this.nextSpeed();
    }
    this.omega += (this.spin-this.omega)*0.055;
    this.angle += this.omega/hz;
    this.sin = Math.sin(this.angle);
    this.cos = Math.cos(this.angle);
    if (this.time >= this.nextRemoval) {
      this.walls = this.walls.filter(w=>w.until>this.time);
      this.segments = this.walls.flatMap(w=>w.segments);
      this.nextRemoval = Math.min(...this.walls.map(w=>w.until));
    }
    for (const p of this.balls) {
      p.lastY = p.y;
      p.vx *= 0.991;
      p.vy = p.vy*0.991 + 710/hz;
      const scale = Math.max(1,Math.sqrt(p.vx*p.vx+p.vy*p.vy)/510);
      p.vx /= scale; p.vy /= scale;
      p.x += p.vx/hz; p.y += p.vy/hz;
    }
    for(let i=0; i<5; i++) {
      contacts(this.balls,this.r,0.42);
      for (const p of this.balls) {
        hitMaze(p,this);
        bowl(p,this.r);
      }
    }
    const crossed = this.balls.filter(p=>p.lastY<track.finish && p.y>=track.finish &&
        Math.abs(p.x-track.x)<=track.gate-this.r);
    if (!crossed.length) return;
    const fraction = p=>(track.finish-p.lastY)/(p.y-p.lastY);
    crossed.sort((a,b)=>fraction(a)-fraction(b));
    for (const p of crossed) {
      this.winners.push(p.id);
      this.times.push((this.frame-1+fraction(p))/hz);
      this.emit('escape',p);
      this.balls.splice(this.balls.indexOf(p),1);
      if (this.finished) break;
    }
  }
}

export class TailGame extends Arena {
  constructor(count, limit, random = Math.random) {
    super(count,limit,random);
    this.changes = 0;
    // Each shuffled cell fits a whole body and two beads, facing any direction.
    this.spawn(41,edge,bottom);
    this.tailR = Math.round(this.r * 0.21);
    this.spacing = this.tailR*2 + 3;
    this.r -= this.spacing;
    this.players = this.balls.map(body => {
      const angle = random()*tau;
      const dx = Math.cos(angle), dy = Math.sin(angle);
      body.x += dx*this.spacing;
      body.y += dy*this.spacing;
      const link = this.r + this.tailR + 3;
      const bead = d => ({ x:body.x-d*dx, y:body.y-d*dy, vx:0, vy:0, joining:false });
      return { body, tail:[bead(link),bead(link+this.spacing)], angle, curve:0, steerAt:0, reached:0 };
    });
    // Only bodies have seat IDs. Beads change owners but never enter or leave play.
    this.beads = this.players.flatMap(player => player.tail);
  }

  ranking() {
    // The original order is shuffled, including ties at the start.
    return [...this.players].sort((a,b) => b.tail.length - a.tail.length || a.reached - b.reached);
  }

  finish() {
    if (!this.finished) this.winners = this.ranking().slice(0,this.limit).map(p => p.body.id);
    return this.winners;
  }

  speed(player) { return 66 + 95 / (1 + player.tail.length*0.32); }

  steer(player) {
    const body = player.body;
    if (this.frame >= player.steerAt) {
      // With fewer opponents, steer toward the first bead more often to break long orbits.
      const late = this.players.length <= 8;
      let nearest, best = Infinity;
      for (const other of this.players) {
        if (other === player) continue;
        const target = late && this.random() < 0.65
          ? other.tail[0] : other.tail[Math.floor(this.random()*other.tail.length)];
        const d = (body.x-target.x)**2 + (body.y-target.y)**2;
        if (d < best) { best = d; nearest = target; }
      }
      const wander = (this.random()-0.5) * 2.4;
      const chase = nearest && this.random() < (late ? 0.67 : 0.36);
      const desired = chase ? Math.atan2(nearest.y-body.y, nearest.x-body.x) : player.angle + wander;
      const delta = desired - player.angle;
      const steering = late ? 3.1 : 1;
      player.curve = clamp(steering*Math.atan2(Math.sin(delta), Math.cos(delta)), -4, 4);
      player.steerAt = this.frame + Math.round((late ? 15 : 38) + this.random()*32);
    }

    const margin = edge + this.r + 65;
    let turn = player.curve;
    if (body.x < margin || body.y < margin || body.x > width-margin || body.y > height-margin) {
      const delta = Math.atan2(height/2-body.y, width/2-body.x) - player.angle;
      turn = 3.4 * Math.sign(Math.sin(delta)) * Math.min(1, Math.abs(Math.atan2(Math.sin(delta), Math.cos(delta))));
    }
    player.angle += turn/hz;
    const speed = this.speed(player);
    body.vx = Math.cos(player.angle)*speed;
    body.vy = Math.sin(player.angle)*speed;
    body.x += body.vx/hz;
    body.y += body.vy/hz;
  }

  follow(player) {
    let prev = player.body;
    let angle = player.angle + Math.PI;
    for (const p of player.tail) {
      const link = prev === player.body ? this.r + this.tailR + 3 : this.spacing;
      // Carry the rebound into the next step, then pull toward the preceding bead.
      const x = p.x + p.vx*0.58/hz, y = p.y + p.vy*0.58/hz;
      const bend = Math.atan2(y-prev.y,x-prev.x) - angle;
      angle += clamp(Math.atan2(Math.sin(bend),Math.cos(bend)), -0.9, 0.9);
      const dx = prev.x + link*Math.cos(angle) - p.x;
      const dy = prev.y + link*Math.sin(angle) - p.y;
      const d = Math.hypot(dx,dy);
      // Do not count a detached section flying across the board as a new hit.
      if (p.joining) {
        const move = d > 15 ? 15/d : 1;
        p.x += dx*move;
        p.y += dy*move;
        p.joining = d > 15 || prev.joining === true;
        p.vx = p.vy = 0;
      } else {
        const move = d > 7 ? 6/d : 0.85;
        p.x += dx*move;
        p.y += dy*move;
        p.vx = dx*move*hz;
        p.vy = dy*move*hz;
      }
      angle = Math.atan2(p.y-prev.y,p.x-prev.x);
      prev = p;
    }
  }

  takeTail(player, other, index) {
    if (player === other || !player.tail.length || !other.tail[index] || this.players.length <= this.limit) return false;
    const tail = other.tail.splice(index);
    for (const p of tail) p.joining = true;
    player.tail.push(...tail);
    player.reached = other.reached = this.frame;
    this.changes++;
    this.emit('cut',player.body,tail.length);
    if (!other.tail.length) {
      const body = other.body;
      this.players.splice(this.players.indexOf(other),1);
      this.balls.splice(this.balls.indexOf(body),1);
      this.emit('out',body);
    }
    return true;
  }

  catches() {
    const reach = (this.r + this.tailR)**2;
    for (const player of [...this.players]) {
      if (this.players.length === this.limit) return;
      if (!player.tail.length) continue; // Eliminated earlier in the same frame.
      const body = player.body;
      for (const other of this.players) {
        if (player === other) continue;
        const index = other.tail.findIndex(p => !p.joining &&
          (p.x-body.x)**2 + (p.y-body.y)**2 <= reach);
        if (index >= 0) {
          this.takeTail(player,other,index);
          break;
        }
      }
    }
  }

  step() {
    for (const player of this.players) this.steer(player);
    contacts(this.balls,this.r,1);
    for (const player of this.players) {
      const body = player.body;
      borders(body,this.r,edge,false,1);
      player.angle = Math.atan2(body.vy,body.vx);
      this.follow(player);
    }
    contacts(this.beads,this.tailR,1);
    for (const p of this.beads) borders(p,this.tailR,edge,false,1);
    this.catches();
    if (this.players.length === this.limit) this.finish();
  }
}
