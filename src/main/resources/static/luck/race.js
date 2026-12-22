import { paths } from './courses.js';

const exits = [
  [15.1, 16, 111.75],
  [12, 13, 83],
  [12, 14, 91.8],
];
const inlets = [null, [9.25, 16.5], [9, 17], [3, 20]];
export const stepMs = 10;

function wall(a, b) {
  return {
    type: 'static',
    position: { x: 0, y: 0 },
    props: { density: 1, angularVelocity: 0, restitution: 0 },
    shape: { type: 'polyline', rotation: 0, points: [a, b] },
  };
}

function trimEntrance(entity) {
  const shape = entity.shape;
  const pos = entity.position;
  // Clip long vertical walls at the new inlet. Polyline coordinates are body-relative.
  if (shape.type === 'polyline' && pos.y + shape.points[0][1] < -100) {
    const first = shape.points.findIndex((p) => p[1] + pos.y >= 0);
    const x = shape.points[first - 1][0];
    shape.points = shape.points.slice(first);
    if (shape.points[0][1] + pos.y > 0) shape.points.unshift([x, -pos.y]);
  } else if (shape.type === 'box' && pos.y - shape.height < -100) {
    shape.height = (pos.y + shape.height) / 2;
    pos.y = shape.height;
  }
}

function bumper(x, y, radius, restitution, pop = false) {
  return {
    type: 'static',
    position: { x, y },
    props: { density: 1, angularVelocity: 0, restitution, life: pop ? 1 : -1 },
    shape: { type: 'circle', radius, pop },
  };
}

// Use section-local coordinates so the same obstacles also work in relay courses.
function obstacles(part, stage, entrants) {
  const entities = structuredClone(stage.entities);
  if (part === 0) {
    for (const [x, y] of [[10.3, 11.8], [12.9, 11.8], [7.5, 14.6], [10.8, 15.2], [5.1, 18], [9.25, 18.6]]) {
      entities.push(bumper(x, y, 0.44, 0.83));
    }
  } else if (part === 1 || part === 3) {
    for (const { position, shape, props } of entities) {
      // Soften repeated bumper hits once at setup, without changing the clock or blades.
      if (shape.type === 'circle') props.restitution = Math.min(props.restitution, 1.35);
      if (part === 1 && position.y === 10 && shape.type === 'box' && props.angularVelocity) shape.blade = true;
    }
  } else if (part === 2) {
    // With just two marbles the return lanes can take minutes to clear four layers.
    const first = entrants === 2 ? 2 : 0;
    entities.push(bumper(13, 78.65, bubbleRadii[first], 1.12, 'center'));
    for (const x of [10.35, 15.65]) entities.push(bumper(x, 75.4, bubbleRadii[first + 1], 1.12, 'side'));
  }
  return entities;
}

const bubbleRadii = [1.3, 1.02, 0.78, 0.56];

export function course(stages, index, entrants) {
  const path = paths[index];
  if (!path) throw new Error('코스 번호를 확인해 주세요.');
  const entities = [],
    sections = [];
  let offset = 0;
  for (const [n, part] of path.entries()) {
    if (n > 0) {
      const front = exits[path[n - 1]];
      const y = offset + front[2];
      offset = y + 7;
      for (const side of [0, 1]) entities.push(wall([front[side], y], [inlets[part][side], offset]));
    }
    const stage = stages[part];
    sections.push({ part, y: offset, goal: offset + stage.goalY });
    for (const entity of obstacles(part, stage, entrants)) {
      if (n > 0) trimEntrance(entity);
      entity.position.y += offset;
      entities.push(entity);
    }
  }
  return { entities, sections, goalY: sections.at(-1).goal };
}

// The third course has two return lanes below the funnel. A marble in a
// side lane still has to come back up and cannot outrank one inside the chute.
function byPosition(a, b) {
  return b.depth - a.depth || b.y - a.y || a.id - b.id;
}

export class Race {
  constructor(physics, track, rows) {
    this.physics = physics;
    this.track = track;
    this.ticks = 0;
    this.balls = [];
    physics.clearMarbles();
    physics.clear();
    physics.createStage(track);
    this.bladeY = track.entities.find((e) => e.shape.blade)?.position.y;
    this.bubbles = track.entities.filter((e) => e.shape.pop);
    this.mouth = this.bubbles.find((e) => e.shape.pop === 'center')?.position;
    this.pulses = [];
    // Shuffle tokens once. Names are display only and never parsed as weights.
    const order = [...rows];
    for (let i = order.length - 1; i > 0; --i) {
      const j = Math.floor(Math.random() * (i + 1));
      [order[i], order[j]] = [order[j], order[i]];
    }
    const cols = Math.min(rows.length, 10);
    // Box2D and the painter both index marbles from zero. A roster ID may have gaps.
    for (const [id, { token, label }] of order.entries()) {
      const inRow = Math.min(cols, rows.length - Math.floor(id / cols) * cols);
      const x = 13 + ((id % cols) - (inRow - 1) / 2) * 0.58;
      const y = 4.5 - Math.floor(id / cols) * 0.74;
      physics.createMarble(id, x, y);
      this.balls.push({ id, token, label, x, y, prevX: x, prevY: y, depth: y, best: y, since: 0 });
    }
    this.leader = this.balls[0];
    this.rival = this.balls[1];
  }

  start() {
    this.physics.start();
  }

  topFive() {
    // Rank by current depth. A rebound can lose places even at 99% progress.
    const leaders = [...this.balls].sort(byPosition);
    if (this.winner && this.winner !== leaders[0]) {
      leaders.splice(leaders.indexOf(this.winner), 1);
      leaders.unshift(this.winner);
    }
    return leaders.slice(0, 5);
  }

  // The engine removes a one-hit circle on real contact. Check all three
  // together so two simultaneous hits both shrink on the same physics step.
  checkBubbles() {
    const { bubbles, physics, mouth } = this;
    if (!bubbles.length || !this.balls.some((b) => Math.abs(b.y - mouth.y) < 7)) return;
    const live = physics.getEntities().filter((e) => e.shape.pop);
    for (let i = bubbles.length - 1; i >= 0; --i) {
      const { shape, props, position } = bubbles[i];
      if (live.some((e) => e.shape === shape)) continue;
      const { x, y } = position;
      this.pulses.push({ x, y, radius: shape.radius, tick: this.ticks });
      const radius = bubbleRadii[bubbleRadii.indexOf(shape.radius) + 1];
      if (radius) {
        bubbles[i] = bumper(x, y, radius, props.restitution, shape.pop);
        physics.createEntities([bubbles[i]]);
      } else {
        bubbles.splice(i, 1);
      }
    }
  }

  step() {
    if (this.winner) return this.winner;
    this.ticks++;
    this.physics.step(stepMs / 1000);
    let fraction = Infinity;
    let leader, rival;
    for (const b of this.balls) {
      const p = this.physics.getMarblePosition(b.id);
      if (p.y >= this.track.goalY) {
        // Resolve simultaneous crossings inside a physics step by crossing time.
        const f = (this.track.goalY - b.y) / (p.y - b.y);
        if (f < fraction) {
          fraction = f;
          this.winner = b;
        }
      }
      b.prevX = b.x;
      b.prevY = b.y;
      b.x = p.x;
      b.y = p.y;
      const mouth = this.mouth;
      const inReturn = mouth && b.y > mouth.y && b.y < mouth.y + 10 && Math.abs(b.x - mouth.x) > 1;
      b.depth = inReturn ? mouth.y : b.y;
      if (!leader || byPosition(b, leader) < 0) {
        rival = leader;
        leader = b;
      } else if (!rival || byPosition(b, rival) < 0) {
        rival = b;
      }
      if (b.y > b.best + 0.2) {
        b.best = b.y;
        b.since = this.ticks;
      } else if (this.ticks - b.since > 400) {
        this.physics.shakeMarble(b.id);
        b.since = this.ticks;
      }
    }
    this.leader = leader;
    this.rival = rival;
    this.checkBubbles();
    return this.winner;
  }
}
