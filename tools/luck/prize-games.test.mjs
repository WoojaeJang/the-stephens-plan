import assert from 'node:assert/strict';
import test from 'node:test';
import { BlackHole } from '../../src/main/resources/static/luck/prize-games.js';

function random(seed) {
  return () => (seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0) / 4294967296;
}

test('a star travels in a straight line and reflects at either wall', () => {
  const board = new BlackHole(2,1,1.4,random(3));
  const p = board.stars[0];
  Object.assign(p,{x:board.size+0.5, y:100, vx:-60,vy:12});
  board.advance(1/60);
  assert.equal(p.vx,60);
  assert.equal(p.vy,12);
  assert.equal(p.x,board.size+0.5);
  p.y = board.height - board.size;
  board.advance(2/60);
  assert.equal(p.vy,-12);
  assert.equal(p.vx,60);
});

test('simultaneous contacts stop at the requested count', () => {
  const board = new BlackHole(8,3,1.5,random(1));
  for (const s of board.stars) Object.assign(s,{x:board.width/2, y:board.height/2});
  assert.equal(board.advance(1).length,5);
  assert.equal(board.stars.length,3);
  assert.deepEqual(board.advance(2),[]);
});

test('frame rate does not change survival or elimination order', () => {
  for (const count of [2, 10, 40, 42, 225]) {
    for (const limit of [1,Math.ceil(count/2), count-1]) {
      const make = () => new BlackHole(count,limit,1.39,random(177));
      const slow = make(), fast = make();
      const lost = slow.advance(51);
      assert.equal(slow.stars.length,limit);
      assert.equal(new Set(lost).size, count-limit);
      const actual = [];
      for (let i = 1; i < 52 * 60; i++) actual.push(...fast.advance(i/60));
      assert.deepEqual(actual,lost);
      assert.deepEqual(slow.stars,fast.stars);
    }
  }
});

test('stars only disappear on contact with the expanding circle', () => {
  const board = new BlackHole(42,3,1.4,random(40));
  for (let n = 1; n < 3200 && !board.finished; n++) {
    const previous = board.radius;
    const stars = new Map(board.stars.map(p => [p.id,p]));
    const lost = board.advance(n/60);
    assert.ok(previous <= board.radius);
    for (const id of lost) {
      const p = stars.get(id);
      assert.ok(board.distance(p.x,p.y) <= board.radius + board.size);
    }
  }
  assert.ok(board.finished);
});
