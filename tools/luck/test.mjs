import assert from 'node:assert/strict';
import { build } from 'esbuild';
import { createRequire } from 'node:module';
import { Race, course, stepMs } from '../../src/main/resources/static/luck/race.js';
import { paths, pairOrder, courses } from '../../src/main/resources/static/luck/courses.js';
import { Playback } from '../../src/main/resources/static/luck/motion.js';
import { follow } from '../../src/main/resources/static/luck/painter.js';

// Node's Box2D entry loads the same WASM locally, without a browser or HTTP server.
globalThis.fetch = undefined; // Force the Emscripten Node loader to use fs for Windows paths.
const { outputFiles } = await build({
  stdin: {
    contents: `export { Box2dPhysics } from 'roulette/src/physics-box2d.ts';
    export { stages } from 'roulette/src/data/maps.ts';`,
    resolveDir: process.cwd(),
  },
  bundle: true,
  platform: 'node',
  format: 'cjs',
  external: ['box2d-wasm'],
  write: false,
});
const lib = {};
Function('module', 'require', outputFiles[0].text)(lib, createRequire(import.meta.url));
const { Box2dPhysics, stages } = lib.exports;
const original = JSON.stringify(stages);
const log = [];
// One WASM runtime for the suite. Each Race clears the previous bodies.
const physics = new Box2dPhysics();
await physics.init();
assert.deepEqual(pairOrder.map((i) => courses[i]), [
  '1 → 2', '3 → 4', '1 → 3', '2 → 4', '1 → 4', '2 → 3',
]);
for (let i = 0; i < 6; i += 2) {
  const parts = pairOrder.slice(i, i + 2).flatMap((index) => paths[index]);
  assert.deepEqual(parts.sort(), [0, 1, 2, 3]);
}
for (let index = 0; index < paths.length; index++) {
  const stats = [];
  const track = course(stages, index);
  assert.deepEqual(
    track.sections.map((s) => s.part),
    [[0], [1], [2], [3], [0, 1], [2, 3], [0, 1, 2, 3], [0, 2], [1, 3], [0, 3], [1, 2]][index],
  );
  const parts = track.sections.map((s) => s.part);
  for (const { part, y, goal } of track.sections) {
    if (part !== 1 && part !== 3) continue;
    const bumpers = track.entities.filter(e =>
      e.shape.type === 'circle' && e.position.y >= y && e.position.y <= goal);
    assert.ok(bumpers.length > 0);
    assert.ok(bumpers.every(e => e.props.restitution === 1.35));
  }
  const blades = track.entities.filter((e) => e.shape.blade);
  assert.equal(blades.length, parts.includes(1) ? 3 : 0);
  for (const blade of blades) {
    const source = stages[1].entities.find((e) => e.position.x === blade.position.x && e.position.y === 10);
    const { blade: tagged, ...shape } = blade.shape;
    assert.ok(tagged);
    assert.deepEqual(shape, source.shape);
    assert.deepEqual(blade.props, source.props);
  }
  if (parts.includes(0)) {
    assert.equal(track.entities.filter((e) => e.shape.type === 'circle' && e.position.y < 19).length, 6);
  }
  for (const count of [2, 10, 42, ...Array(index < 4 ? 1 : 10).fill(40)]) {
    // The projector includes participant IDs, even when the host excludes people.
    const entries = Array.from({ length: count }, (_, i) => ({ id: 11 + 3 * i, token: 'B' + i, label: 'Same*2/3' }));
    const race = new Race(physics, course(stages, index, count), entries);
    assert.equal(race.balls.length, count);
    assert.ok(race.balls.every((ball, i) => ball.id === i));
    assert.deepEqual(new Set(race.balls.map(b => b.token)), new Set(entries.map(e => e.token)));
    const initial = race.balls.map((b) => b.token);
    assert.equal(race.topFive().length, Math.min(5, count));
    assert.equal(race.topFive()[0], race.leader);
    assert.equal(race.bubbles.length, parts.includes(2) ? 3 : 0);
    assert.equal(!!race.mouth, parts.includes(2));
    const initialBubbles = [...race.bubbles];
    race.start();
    const playback = new Playback(race);
    const passed = new Set();
    const frame = 1000 / [24, 30, 60, 120][stats.length % 4];
    let ms = 0;
    while (!race.winner && race.ticks < 24000) {
      playback.advance(frame);
      ms += frame;
      assert.ok(playback.intervalMs >= stepMs && playback.intervalMs <= 5 * stepMs);
      assert.ok(playback.alpha >= 0 && playback.alpha <= 1);
      assert.notEqual(race.leader, race.rival);
      assert.ok(race.leader.depth >= race.rival.depth);
      if (!race.winner && race.ticks % 15 === 0) {
        const leaders = race.topFive();
        assert.equal(new Set(leaders.map((b) => b.token)).size, Math.min(5, count));
        assert.equal(leaders[0], race.leader);
        assert.equal(leaders[1], race.rival);
        assert.ok(leaders.every((b, i) => i === 0 || b.depth <= leaders[i - 1].depth));
      }
      if (playback.bestY < track.sections.at(-1).y) {
        assert.equal(playback.intervalMs, playback.cruiseMs);
        assert.equal(playback.zoom, 1);
      }
      for (const { goal } of track.sections.slice(0, -1)) if (playback.bestY >= goal) passed.add(goal);
    }
    assert.ok(race.winner, `No finish after ${race.ticks} ticks in ${courses[index]} (${count} marbles, lead at ${race.leader.y})`);
    assert.equal(playback.zoom, 4);
    assert.equal(playback.alpha, 1);
    assert.ok(playback.extraMs > 0 && playback.extraMs <= playback.profile.budgetMs);
    assert.equal(passed.size, track.sections.length - 1);
    assert.ok(race.winner.y >= track.goalY);
    assert.equal(race.topFive()[0], race.winner);
    assert.deepEqual(race.balls.map((b) => b.token), initial);
    for (const bubble of initialBubbles) {
      const center = bubble.shape.pop === 'center';
      const impacts = race.pulses.filter((p) => p.x === bubble.position.x).map((p) => p.radius);
      const sizes = (center ? [1.3, 1.02, 0.78, 0.56] : [1.02, 0.78, 0.56]).slice(count === 2 ? 2 : 0);
      assert.equal(bubble.shape.radius, sizes[0]);
      assert.deepEqual(impacts, center ? sizes : sizes.slice(0, impacts.length));
      const live = physics.getEntities().find((e) => e.shape.pop && e.x === bubble.position.x);
      assert.equal(live?.shape.radius, sizes[impacts.length]);
    }
    assert.ok(entries.some((e) => e.token === race.winner.token));
    assert.equal(race.step(), race.winner);
    stats.push(+(ms / 1000).toFixed(2));
  }
  const forty = stats.slice(3).sort((a, b) => a - b);
  const mid = Math.floor(forty.length / 2);
  log.push({
    course: courses[index],
    median40: Number(((forty[mid] + forty[forty.length - mid - 1]) / 2).toFixed(2)),
    runs: stats.length,
    fastest: Math.min(...stats),
    slowest: Math.max(...stats),
  });
}
assert.equal(JSON.stringify(stages), original);
console.table(log);

// A rebound changes the ranking immediately, even with duplicate labels.
// A lower side return is still behind the marble that entered the centre.
const funnel = course(stages, 2);
let positions;
const scripted = new Race({
  clearMarbles() {}, clear() {}, createStage() {}, createMarble() {}, step() {},
  getMarblePosition(id) {
    const [x, y] = positions[id];
    return { x, y };
  },
}, funnel, [{ token: 'B0', label: 'same' }, { token: 'B1', label: 'same' }]);
scripted.bubbles = [];
positions = [[13, 74], [10, 70]];
scripted.step();
assert.equal(scripted.topFive()[0].id, 0);
positions = [[13, 67], [10, 72]];
scripted.step();
assert.equal(scripted.topFive()[0].id, 1);
positions = [[13, 80], [10, 86]];
scripted.step();
assert.equal(scripted.topFive()[0].id, 0);
// Both cross in one step. The first to cross wins even if the other travels farther.
positions = [[13, 90.98], [13, 90.85]];
scripted.step();
positions = [[13, 91.04], [13, 91.10]];
scripted.step();
assert.equal(scripted.winner.id, 0);
assert.equal(scripted.topFive()[0], scripted.winner);

// The same simulated approach must finish on the same step at any refresh rate.
for (const fps of [24, 60, 120]) {
  const track = course(stages, 0);
  const race = {
    track,
    leader: { y: track.goalY - 20 },
    ticks: 0,
    step() {
      this.leader.y = track.goalY - 20 + ++this.ticks / 10;
      if (this.leader.y >= track.goalY) this.winner = this.leader;
    },
  };
  const playback = new Playback(race);
  let slowest = 0;
  while (!race.winner) {
    playback.advance(1000 / fps);
    slowest = Math.max(slowest, playback.intervalMs);
  }
  assert.equal(race.ticks, 200);
  assert.equal(slowest, 5 * stepMs);
}

// A blocked exit cannot keep the camera in slow motion indefinitely.
const stalled = { track: course(stages, 1), leader: { y: 4.5 }, step() {} };
const playback = new Playback(stalled);
stalled.leader.y = stalled.track.goalY - 0.5;
for (let i = 0; i < 600; ++i) playback.advance(50);
assert.ok(playback.intervalMs < 1.1 * playback.cruiseMs);

const camera = { x: 13, y: 80, scale: 50 };
const a = { x: 12, y: 81 }, b = { x: 14, y: 80 };
for (let i = 0; i < 120; i++) follow(camera, 1050, 700, a, b, 4, 1000 / 60);
assert.ok(camera.scale > 150 && camera.scale <= 200);
for (const ball of [a, b]) {
  assert.ok((Math.abs(ball.x - camera.x) + 0.25) * camera.scale < 525);
  assert.ok((Math.abs(ball.y - camera.y) + 0.25) * camera.scale < 350);
}
assert.ok(Math.abs(camera.x - 13) < 0.01);

// A single slow refresh must not skip 100 ms of motion in one paint.
// Once rendering recovers, both clocks should show the same race step.
const mockRace = () => ({
  track: course(stages, 3),
  leader: { y: 4.5 },
  ticks: 0,
  step() { ++this.ticks; },
});
const delayed = new Playback(mockRace());
const steady = new Playback(mockRace());
delayed.advance(100);
assert.ok(delayed.frameMs <= 1000 / 30 + 1e-6);
assert.equal(delayed.race.ticks, 2);
for (let i = 0; i < 6; ++i) steady.advance(1000 / 60);
for (let i = 0; i < 30; ++i) {
  steady.advance(1000 / 60);
  delayed.advance(1000 / 60);
  assert.ok(delayed.frameMs <= 20);
}
assert.equal(delayed.deferredMs, 0);
assert.equal(delayed.race.ticks, steady.race.ticks);
assert.ok(Math.abs(delayed.alpha - steady.alpha) < 1e-6);

// Swap the lead between opposite walls. No frame can snap across the lane.
const left = { x: 2.5, y: 90 };
const right = { x: 20.5, y: 90 };
for (const lane of [undefined, { x: 11.5, span: 19 }]) {
  const cam = { x: 11.5, y: 90, scale: 50 };
  for (let i = 0; i < 120; ++i) {
    const [first, second] = i % 2 ? [left, right] : [right, left];
    const before = cam.x;
    follow(cam, 950, 700, first, second, 1, 1000 / 60, lane);
    assert.ok((Math.abs(cam.x - before) * cam.scale) / 950 <= 0.03001);
    if (lane) {
      assert.equal(cam.x, lane.x);
      for (const ball of [left, right]) assert.ok((Math.abs(ball.x - cam.x) + 0.25) * cam.scale < 475);
    }
  }
}
