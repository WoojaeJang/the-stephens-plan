import assert from 'node:assert/strict';
import test from 'node:test';
import { CrownGame, TailGame, EscapeGame, escapeTrack as track } from '../../src/main/resources/static/luck/arena-games.js';

function random(seed) {
  return () => (seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0) / 4294967296;
}

test('a crown moves on contact and cannot be stolen again for one second', () => {
  const game = new CrownGame(4,2,random(1));
  const [a,b,c,d] = game.balls;
  game.onContact(a,b);
  game.onContact(a,c);
  assert.equal(game.transfers,0);
  game.frame = 60;
  game.onContact(a,c);
  assert.equal(a.crown,false);
  assert.equal(c.crown,true);
  game.frame = 119;
  game.onContact(c,d);
  assert.equal(c.crown,true);
  game.frame++;
  game.onContact(c,d);
  assert.equal(d.crown,true);
  assert.equal(game.transfers,2);
  assert.equal(game.owners().length,2);
});

test('the final crown owners win and everyone stays in play', () => {
  const game = new CrownGame(42,3,random(21));
  for (let i=1;i<40;i++) {
    game.advance(i);
    assert.equal(game.owners().length,3);
    assert.equal(game.balls.length,42);
    assert.equal(game.finished,false);
  }
  game.advance(40);
  assert.ok(game.transfers>0);
  assert.deepEqual(game.winners,game.owners().map(p => p.id));
});

test('the drum rotates continuously, previews its next spin and opens shortcuts', () => {
  const game = new EscapeGame(42,41,random(92));
  const second = game.upcoming, walls = game.walls.length;
  assert.ok(walls >= 30);
  assert.ok(game.balls.every(p=>Math.hypot(p.x-track.x,p.y-track.y)<208));
  game.advance(1);
  const angle = game.angle;
  assert.ok(angle>0);
  game.advance(2.5);
  assert.ok(game.angle>angle);
  assert.equal(game.spin,second);
  game.advance(25);
  assert.ok(game.walls.length > 0 && game.walls.length < walls);
});

test('a rotating paddle transfers its motion to a resting marble', () => {
  const velocity = spin => {
    const g = new EscapeGame(2,1,random(4));
    const p = g.balls[0], a = Math.PI/30;
    // Halfway along the 6 degree spoke between the second and third rings.
    const d = track.rail+g.r+0.5;
    p.x = track.x+236.5*Math.cos(a)-d*Math.sin(a);
    p.y = track.y+236.5*Math.sin(a)+d*Math.cos(a);
    g.omega = g.spin = spin;
    g.advance(1/60);
    return p.vy;
  };
  assert.ok(velocity(0)<12);
  assert.ok(velocity(0.6)>100);
});

test('elapsed time and a position near the finish cannot award a winner', () => {
  const g = new EscapeGame(2,1,random(44));
  g.frame = 60*56;
  const p = g.balls[0];
  Object.assign(p,{x:track.x,y:track.finish-2,vx:0,vy:0});
  g.advance(56.01+1/60);
  assert.ok(p.y < track.finish);
  assert.deepEqual(g.winners,[]);
  const events = g.advance(57);
  assert.deepEqual(g.winners,[p.id]);
  assert.equal(events.length,1);
  assert.ok(events[0].y>=track.finish);
});

test('exit order uses the time of crossing within a frame, even when the roster is reversed', () => {
  const g = new EscapeGame(3,2,random(4));
  const [a,b,c] = g.balls;
  Object.assign(a,{x:track.x-25,y:track.finish-1,vx:0,vy:60});
  Object.assign(b,{x:track.x+25,y:track.finish-3,vx:0,vy:305});
  Object.assign(c,{x:track.x,y:track.finish-54,vx:0,vy:200});
  g.advance(1/60);
  assert.deepEqual(g.winners,[b.id,a.id]);
  assert.ok(g.times[0]<g.times[1]);
  assert.ok(g.times[1]<1/60);
  assert.deepEqual(g.advance(60),[]);
});

test('only a crossing through the stationary chute counts, even in a crowded draw', () => {
  const game = new EscapeGame(42,41,random(29));
  const events = game.advance(75);
  assert.deepEqual(events.map(e => e.id),game.winners);
  assert.equal(game.winners.length,41);
  assert.equal(game.balls.length,1);
  assert.ok(events.every(e=>e.y>=track.finish && Math.abs(e.x-track.x)<=track.gate-game.r));
  assert.ok(game.times.every((t,i)=>i===0 || t>=game.times[i-1]));
});

function place(g, player, x, y, angle) {
  Object.assign(player,{angle, curve:0, steerAt:Infinity});
  Object.assign(player.body,{x,y});
  player.tail.forEach((p,i) => {
    const d = g.r + g.tailR + 3 + i*g.spacing;
    Object.assign(p,{x:x-d*Math.cos(angle),y:y-d*Math.sin(angle),vx:0,vy:0,joining:false});
  });
}

test('body collisions bounce both independent players without attaching either body', () => {
  const g = new TailGame(2,1,random(1));
  const [a,b] = g.players;
  place(g,a,410,330,0);
  place(g,b,410+2*g.r+1,330,Math.PI);
  const tails = [[...a.tail],[...b.tail]];
  assert.deepEqual(g.advance(1/60),[]);
  assert.ok(a.body.vx < 0 && b.body.vx > 0);
  g.advance(0.5);
  assert.ok(a.body.x < 410 && b.body.x > 410+2*g.r+1);
  assert.deepEqual(g.balls,[a.body,b.body]);
  assert.deepEqual([a.tail,b.tail],tails);
});

test('two approaching tail tips rebound without changing ownership', () => {
  const g = new TailGame(2,1,random(3));
  const [a,b] = g.players;
  place(g,a,461,330,Math.PI*2/3);
  place(g,b,531,330,Math.PI/3);
  const left = a.tail[1], right = b.tail[1];
  left.vx = 170;
  right.vx = -170;
  assert.deepEqual(g.advance(1/60),[]);
  assert.ok(left.vx < 0 && right.vx > 0);
  assert.ok(right.x-left.x >= 2*g.tailR-0.001);
  assert.equal(a.tail[1],left);
  assert.equal(b.tail[1],right);
});

test('a body touching the tip takes one bead and both players continue', () => {
  const g = new TailGame(2,1,random(3));
  const [a,b] = g.players;
  place(g,b,500,330,0);
  place(g,a,b.tail[1].x,330-g.r-g.tailR-1,Math.PI/2);
  const [first,last] = b.tail;
  const events = g.advance(1/60);
  assert.deepEqual(events.map(e=>[e.type,e.amount]),[['cut',1]]);
  assert.equal(a.tail.length,3);
  assert.equal(a.tail[2],last);
  assert.deepEqual(b.tail,[first]);
  assert.equal(g.finished,false);
  assert.equal(g.players.length,2);
  assert.ok(g.speed(a) < g.speed(b));
});

test('a middle hit transfers just the suffix in order, and a zero-tail player is out for good', () => {
  const g = new TailGame(4,1,random(7));
  const [a,b,c,d] = g.players;
  const [first,second] = b.tail, stolen = [...c.tail];
  assert.equal(g.takeTail(a,a,0),false);
  assert.ok(g.takeTail(b,c,0));
  assert.equal(c.tail.length,0);
  assert.equal(g.players.includes(c),false);
  assert.equal(g.balls.includes(c.body),false);
  const original = [...a.tail];
  place(g,b,500,330,0);
  place(g,a,second.x,330-g.r-g.tailR-1,Math.PI/2);
  place(g,d,780,170,0);
  g.advance(1/60);
  assert.deepEqual(a.tail,[...original,second,...stolen]);
  assert.deepEqual(b.tail,[first]);
  assert.equal(g.takeTail(c,b,0),false);
  assert.ok(g.takeTail(d,b,0));
  assert.equal(b.tail.length,0);
  assert.deepEqual(g.balls,[a.body,d.body]);
  g.advance(10);
  assert.ok(g.players.every(p=>p === a || p === d));
});

test('a first-bead hit eliminates the owner immediately and stops at the exact limit', () => {
  const g = new TailGame(4,3,random(8));
  const [a,b,c,d] = g.players;
  place(g,b,500,330,0);
  place(g,a,b.tail[0].x,330-g.r-g.tailR-1,Math.PI/2);
  place(g,d,780,330,0);
  place(g,c,d.tail[0].x,330-g.r-g.tailR-1,Math.PI/2);
  const events = g.advance(1);
  assert.deepEqual(events.map(e=>[e.type,e.id]),[['cut',a.body.id],['out',b.body.id]]);
  assert.equal(g.frame,1);
  assert.equal(b.tail.length,0);
  assert.deepEqual(g.balls,[a.body,c.body,d.body]);
  assert.deepEqual(g.winners,[a.body.id,c.body.id,d.body.id]);
  assert.deepEqual(g.advance(50),[]);
});

test('equal lengths are ordered by who got there first', () => {
  const g = new TailGame(4,2,random(41));
  const [a,b,c,d] = g.players;
  g.frame = 11;
  g.takeTail(b,c,1);
  g.frame = 12;
  g.takeTail(a,d,1);
  assert.equal(g.ranking()[0],b);
});

test('42 independent bodies start with two beads each, only the original 84 beads ever change owners', () => {
  const g = new TailGame(42,1,random(2));
  const bodies = new Map(g.players.map(p=>[p,p.body]));
  const beads = new Set(g.beads);
  assert.ok(g.tailR < g.r);
  assert.equal(bodies.size,42);
  assert.equal(beads.size,84);
  assert.ok(g.players.every(p=>p.tail.length===2));
  assert.ok(g.beads.every(p=>p.id===undefined));
  for (let tick=1; tick<=45*60 && !g.finished; tick++) {
    g.advance(tick/60);
    for (const e of g.events.filter(e=>e.type==='out')) {
      const gone = [...bodies.keys()].find(p=>p.body.id===e.id);
      assert.equal(gone.tail.length,0);
      bodies.delete(gone);
    }
    const current = g.players.flatMap(p=>p.tail);
    assert.equal(g.players.length,bodies.size);
    assert.deepEqual(g.balls,[...bodies.values()]);
    assert.ok(g.players.every(p=>p.body===bodies.get(p) && p.tail.length>0));
    assert.equal(current.length,84);
    assert.equal(new Set(current).size,84);
    assert.ok(current.every(p=>beads.has(p)));
  }
  assert.equal(g.time,45);
  assert.ok(g.changes>0);
  assert.ok(g.players.length > g.limit);
  assert.deepEqual(g.winners,[]);
  g.advance(46);
  assert.ok(g.time > 45);
  g.advance(300);
  assert.equal(g.players.length,1);
  assert.deepEqual(g.winners,[g.players[0].body.id]);
});

test('only a manual finish picks the top live players before the survivor target is met', () => {
  const g = new TailGame(6,3,random(41));
  const [a,b,c,d,e,f] = g.players;
  g.frame = 1;
  g.takeTail(c,f,1);
  g.frame = 2;
  g.takeTail(b,e,1);
  g.frame = 3;
  g.takeTail(a,d,0);
  assert.equal(g.players.length,5);
  assert.equal(g.finished,false);
  const top = [a.body.id,c.body.id,b.body.id];
  assert.deepEqual(g.finish(),top);
  assert.ok(g.finished);
  assert.deepEqual(g.advance(300),[]);
  assert.equal(g.frame,3);
  assert.deepEqual(g.finish(),top);
});

for (const Game of [CrownGame,EscapeGame,TailGame]) {
  test(Game.name + ' produces the requested count once, regardless of projector refresh rate', () => {
    assert.throws(()=>new Game(42,0),RangeError);
    assert.throws(()=>new Game(2,2),RangeError);
    for (const [n,k] of [[2,1],[42,1],[42,3],[42,41]]) {
      const a = new Game(n,k,random(74)), b = new Game(n,k,random(74));
      // Tail and escape have no winner deadline. These are only test budgets.
      const budget = Game === TailGame ? 300 : Game === EscapeGame ? 75 : a.duration;
      for(let t=0; t<budget && !a.finished; t+=0.14) a.advance(t);
      a.advance(budget);
      b.advance(budget+5);
      if (Game === TailGame) assert.equal(a.players.length,k);
      assert.ok(a.finished);
      assert.equal(a.winners.length,k);
      assert.equal(new Set(a.winners).size,k);
      assert.ok(a.winners.every(i=>Number.isInteger(i) && i>=0 && i<n));
      assert.deepEqual(a.winners,b.winners);
      assert.deepEqual(a.advance(budget+10),[]);
      assert.deepEqual(a.winners,b.winners);
    }
  });
}
