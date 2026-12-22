import assert from 'node:assert/strict';
import test from 'node:test';
import { CollapseGame, remaining, roundMs } from '../../src/main/resources/static/luck/collapse.js';

const rows = (n) => Array.from({ length: n }, (_, id) => ({ token: 'B' + id, label: '구슬 ' + id }));
function random(seed) {
  return () => (seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0) / 4294967296;
}

test('rejects invalid board sizes and impossible survivor targets', () => {
  for (const n of [0, 1, 226]) assert.throws(() => new CollapseGame(rows(n)), RangeError);
  for (const limit of [0, 1.5, 40, 41]) assert.throws(() => new CollapseGame(rows(40), limit), RangeError);
});

test('all survivors can move to distant, disconnected empty tiles', () => {
  const game = new CollapseGame(rows(3), 1, random(10));
  game.tiles = new Set([0, 2, 4, 220, 222, 224]);
  game.balls.forEach((b, i) => { b.cell = 2 * i; });
  game.dropping.clear();
  game.advance();
  assert.deepEqual(new Set(game.balls.map(b => b.cell)), new Set([220, 222, 224]));
});

test('a dangerous drop is limited before warning, even when all occupied tiles come first', () => {
  const game = new CollapseGame(rows(4), 3, () => 0.999999);
  assert.equal(game.dropping.size, 27);
  assert.equal(game.balls.filter(b => game.dropping.has(b.cell)).length, 1);
  game.advance();
  const survivors = game.balls.map(b => b.token);
  assert.equal(survivors.length, 3);
  game.advance();
  assert.deepEqual(game.balls.map(b => b.token), survivors);
});

test('every drop is honored, moves use distinct vacancies, and exactly the target remains', () => {
  assert.equal(roundMs, 5000);
  assert.deepEqual(remaining, [198, 171, 144, 117, 90, 68, 50, 36, 23, 14, 7, 1]);
  for (const [n, target] of [[2, 1], [3, 2], [40, 1], [40, 3], [40, 5], [42, 10], [42, 41], [210, 3], [225, 224]]) {
    for (let seed = 1; seed <= 200; seed++) {
      const game = new CollapseGame(rows(n), target, random(seed));
      assert.equal(game.tiles.size, 225);
      assert.equal(new Set(game.balls.map(b => b.cell)).size, n);
      while (!game.finished) {
        assert.ok(game.round <= remaining.length);
        const safe = new Set([...game.tiles].filter(c => !game.dropping.has(c)));
        assert.equal(safe.size, Math.max(target, remaining[game.round - 1]));
        const last = new Map(game.balls.filter(b => safe.has(b.cell)).map(b => [b.token, b.cell]));
        const occupied = new Set(last.values());
        assert.ok(last.size >= target);
        game.advance();
        assert.deepEqual(game.balls.map(b => b.token), [...last.keys()]);
        assert.deepEqual(game.tiles, safe);
        assert.equal(new Set(game.balls.map(b => b.cell)).size, last.size);
        const moved = game.balls.filter(b => b.cell !== last.get(b.token));
        assert.equal(moved.length, game.finished ? 0 : Math.min(last.size, safe.size - last.size));
        for (const b of moved) assert.ok(safe.has(b.cell) && !occupied.has(b.cell));
      }
      assert.equal(game.balls.length, target);
    }
  }
});
