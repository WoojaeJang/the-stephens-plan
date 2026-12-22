import { stepMs } from './race.js';
import { smooth } from './motion.js';
import { drawMap } from './minimap.js';

const colors = ['#78dfca', '#f0be70', '#8ebfff', '#ed8e96', '#c8a5ff', '#9fd37b', '#f6a778', '#73d6ed'];
export const ballColor = (id) => colors[id % colors.length];
const font = '"Segoe UI", "Malgun Gothic", sans-serif';
const tau = Math.PI * 2;
const mix = (a, b, t) => a + (b - a) * t;

// Build these gradients once per iframe. A live draw can contain 40 marbles.
function texture(width, height, paint) {
  const tile = document.createElement('canvas');
  tile.width = width;
  tile.height = height;
  paint(tile.getContext('2d'));
  return tile;
}

function marbleImage(color) {
  return texture(160, 160, (c) => {
    const g = c.createRadialGradient(54, 47, 0, 80, 80, 76);
    g.addColorStop(0, '#fff');
    g.addColorStop(0.32, color);
    g.addColorStop(0.8, color);
    g.addColorStop(1, '#283444');
    c.fillStyle = g;
    c.beginPath();
    c.arc(80, 80, 76, 0, tau);
    c.fill();
    c.strokeStyle = color;
    c.lineWidth = 5;
    c.stroke();
    c.fillStyle = '#ffffffac';
    c.beginPath();
    c.arc(59, 40, 11, 0, tau);
    c.fill();
  });
}

function trackBackground() {
  return texture(480, 320, (c) => {
    const g = c.createRadialGradient(240, 138, 0, 240, 138, 346);
    g.addColorStop(0, '#1e374b');
    g.addColorStop(0.76, '#0b182a');
    g.addColorStop(1, '#08101b');
    c.fillStyle = g;
    c.fillRect(0, 0, 480, 320);
  });
}

// Keep both sides of a split in frame. Coordinates are local to a section,
// so a solo course and its relay leg have the same framing.
const lanes = [
  { from: 29, to: 60, x: 12.5, span: 25 },
  { from: 36, to: 63, x: 12, span: 19 },
  { from: 0, to: 68, x: 13, span: 24 },
  { from: 0, to: 193, x: 11.5, span: 19 },
];

// Use the same camera for close finishes and solo breakaways. A distant
// runner-up gradually leaves the shot instead of pulling the leader off screen.
export function follow(cam, w, h, leader, rival, zoom, dt, lane) {
  const base = Math.min(w / (lane?.span ?? 19), h / 14);
  const dx = rival.x - leader.x;
  const dy = rival.y - leader.y;
  const pair = 1 - smooth((Math.max(Math.abs(dx) * 0.7, Math.abs(dy)) - 5) / 3);
  const fit = Math.min((w * 0.78) / (Math.abs(dx) + 1.1), (h * 0.6) / (Math.abs(dy) + 1.2));
  // Leave more room to see the finish approaching on a solo free fall.
  const target = base * (1 + (zoom - 1) * (0.55 + 0.45 * pair));
  const scale = mix(target, Math.min(target, fit), pair);
  cam.scale = mix(cam.scale, scale, 1 - Math.exp(-dt / 420));

  const width = w / cam.scale;
  const height = h / cam.scale;
  const focusX = lane?.x ?? (leader.x + dx * pair * 0.5);
  const lookAhead = 0.12 + (1 - pair) * (zoom - 1) * 0.05;
  const focusY = leader.y + dy * pair * 0.5 + height * lookAhead;
  // A rebound can put a new leader at the opposite wall in one tick.
  // Limit lateral travel in screen units even when first place changes.
  const pan = (focusX - cam.x) * (1 - Math.exp(-dt / 175));
  const limit = width * 0.0018 * dt;
  cam.x += Math.max(-limit, Math.min(limit, pan));
  cam.y = mix(cam.y, focusY, 1 - Math.exp(-dt / 115));
  // Leave the faster vertical tracking in place for the final drop.
  cam.y = Math.max(leader.y - height * 0.25, Math.min(leader.y + height * 0.32, cam.y));
}

// Hold a wider shot while the pack hits a cluster, including the side paths.
function overview(cam, w, h, x, y, height, dt) {
  const blend = 1 - Math.exp(-dt / 175);
  cam.scale = mix(cam.scale, Math.min(w / 19, h / height), blend);
  cam.x = mix(cam.x, x, blend);
  cam.y = mix(cam.y, y, blend);
}

// One projection for the entire world, including the three intermediate passages.
export class Painter {
  constructor(canvas) {
    this.canvas = canvas;
    this.ctx = canvas.getContext('2d', { alpha: false });
    this.camera = { x: 13, y: 2, scale: 0 };
    this.marbles = colors.map(marbleImage);
    this.background = trackBackground();
    this.slowFrames = 0;
    this.reduced = false;
  }

  size() {
    const w = this.canvas.clientWidth;
    const h = (this.h = this.canvas.clientHeight);
    this.inset = Math.round(Math.min(w * 0.16, h * 0.25));
    this.w = w - this.inset;
    this.mapLayer = null;
    if (!w || !h) return;
    // Only scale the animated canvas. QR and standings stay at native resolution.
    const pixelBudget = this.reduced ? 1152000 : 1440000;
    const ratio = Math.min(this.reduced ? 1 : 1.25, window.devicePixelRatio || 1, Math.sqrt(pixelBudget / (w * h)));
    if (this.canvas.width !== Math.round(w * ratio) || this.canvas.height !== Math.round(h * ratio)) {
      this.canvas.width = Math.round(w * ratio);
      this.canvas.height = Math.round(h * ratio);
    }
    this.ctx.setTransform(this.canvas.width / w, 0, 0, this.canvas.height / h, 0, 0);
  }

  draw(playback, dt, countdown) {
    // One downgrade per draw, only after repeated missed frames. Leave the
    // physics clock, scoreboard and all position markers at full cadence.
    if (!this.reduced && countdown <= 0 && dt > 0) {
      this.slowFrames = Math.max(0, this.slowFrames + (dt > 25 ? 2 : -1));
      if (this.slowFrames >= 10) {
        this.reduced = true;
        this.size();
      }
    }
    if (!this.w || !this.h) this.size();
    const { w, h, ctx: c, camera: cam } = this;
    if (!w || !h) return;
    const { race, alpha, bestY } = playback;
    const { mouth, bladeY } = race;
    const waiting = countdown > 0;
    if (this.race !== race) {
      this.race = race;
      this.mapLayer = null;
      this.rotations = new Map();
      for (const { shape, props } of race.track.entities) {
        if (props.angularVelocity) this.rotations.set(shape, (props.angularVelocity * stepMs) / 1000);
      }
      this.sprites = race.balls.map(({ id, label }) => ({ id, label, color: ballColor(id), trail: [] }));
    }
    // Measure the labels at the gate, before the first moving frame.
    const size = Math.max(13, Math.min(23, h * 0.032));
    if (this.sprites[0]?.labelSize !== size) {
      c.font = '700 ' + size + 'px ' + font;
      for (const b of this.sprites) {
        b.labelSize = size;
        b.labelWidth = c.measureText(b.label).width + 16;
      }
    }
    // Interpolate only what we paint. Scoring always reads the fixed-step positions.
    for (const b of race.balls) {
      const sprite = this.sprites[b.id];
      sprite.x = mix(b.prevX, b.x, alpha);
      sprite.y = mix(b.prevY, b.y, alpha);
    }
    const leader = this.sprites[(race.winner ?? race.leader).id];
    const second = race.winner && race.winner !== race.leader ? race.leader : race.rival;
    const rival = this.sprites[second?.id] ?? leader;
    // A delayed frame must not cause an additional camera lurch.
    const cameraMs = Math.min(playback.frameMs, 34);
    if (waiting || !cam.scale) {
      const lines = Math.ceil(race.balls.length / 10);
      cam.scale = Math.min(w / 7.7, h / (lines * 0.74 + 1.8));
      cam.x = 13;
      cam.y = 4.5 - (lines - 1) * 0.37;
    } else if (bladeY != null && bestY > bladeY - 3 && bestY < bladeY + 7) {
      const exit = smooth((bestY - bladeY - 1) / 6);
      overview(cam, w, h, 13, bladeY + 0.5 + 6 * exit, 17, cameraMs);
    } else if (mouth && bestY > mouth.y - 11 && bestY < mouth.y + 1) {
      const focusY = Math.min(mouth.y - 0.7, leader.y + 6);
      overview(cam, w, h, mouth.x, focusY, 21, cameraMs);
    } else {
      const section = race.track.sections.findLast((s) => bestY >= s.y);
      const lane = lanes[section.part];
      const y = bestY - section.y;
      const wide = y >= lane.from && y <= lane.to && (playback.zoom === 1 || section.part === 2);
      const other = rival.y > leader.y ? leader : rival;
      // The two slopes on course 1 still feed competing marbles from opposite
      // sides. Save the tight close-up for the narrow chute at y=107.5.
      const zoom = section.part === 0 && y < 107.5 ? Math.min(1.9, playback.zoom) : playback.zoom;
      follow(cam, w, h, leader, other, wide ? 1 : zoom, cameraMs, wide ? lane : null);
    }
    const s = cam.scale;
    const px = (x) => w / 2 + (x - cam.x) * s;
    const py = (y) => h / 2 + (y - cam.y) * s;

    const entities = race.physics.getEntities();
    // Align the rotating bars with the same instant as the marbles, including
    // frames between slow physics ticks. getEntities() returns display snapshots.
    if (race.ticks > 0) {
      for (const e of entities) {
        const spin = this.rotations.get(e.shape);
        if (spin) e.angle -= spin * (1 - alpha);
      }
    }
    c.save();
    c.translate(this.inset, 0);
    c.drawImage(this.background, 0, 0, w, h);
    c.fillStyle = '#b9d5ec26';
    const stride = s * (waiting ? 0.45 : 1.15);
    for (let x = px(13) % stride; x < w; x += stride)
      for (let y = py(0) % stride; y < h; y += stride) c.fillRect(x, y, 1.6, 1.6);

    c.save();
    c.translate(px(0), py(0));
    c.scale(s, s);
    for (const entity of entities) {
      const { x, y, angle, shape } = entity;
      if (
        shape.type !== 'polyline' &&
        Math.abs(y - cam.y) > h / s / 2 + (shape.radius ?? Math.hypot(shape.width, shape.height)) + 1
      )
        continue;
      c.save();
      c.translate(x, y);
      c.rotate(angle + (shape.rotation ?? 0));
      c.beginPath();
      if (shape.type === 'polyline') {
        for (const [u, v] of shape.points) c.lineTo(u, v);
        c.lineJoin = c.lineCap = 'round';
        c.strokeStyle = '#050d18';
        c.lineWidth = 0.21;
        c.stroke();
        c.lineWidth = 0.105;
        c.strokeStyle = '#8eacbd';
        c.stroke();
        c.strokeStyle = '#d9eff8';
        c.lineWidth = 0.026;
        c.stroke();
      } else {
        if (shape.type === 'box')
          c.roundRect(
            -shape.width,
            -shape.height,
            2 * shape.width,
            2 * shape.height,
            Math.min(0.1, shape.height, shape.width),
          );
        else c.arc(0, 0, shape.radius, 0, tau);
        if (shape.pop) {
          const r = shape.radius;
          const glow = c.createRadialGradient(-r * 0.3, -r * 0.38, 0, 0, 0, r);
          glow.addColorStop(0, '#e6fffa');
          glow.addColorStop(0.18, '#56d7d1');
          glow.addColorStop(0.7, '#196d94');
          glow.addColorStop(1, '#62fbe0');
          c.fillStyle = glow;
          c.fill();
          c.strokeStyle = '#c6fff3';
          c.lineWidth = 0.055;
          c.stroke();
          c.restore();
          continue;
        }
        const tone = shape.blade ? '#ffe4a0' : entity.life > 0 ? '#5bccc3' : '#e8c483';
        c.fillStyle = shape.blade ? '#da7e39' : entity.life > 0 ? '#235e6d' : '#815c37';
        c.fill();
        c.strokeStyle = tone;
        c.lineWidth = 0.055;
        c.stroke();
        if (shape.type === 'box' && Math.max(shape.width, shape.height) > 0.65 && shape.height < 50) {
          c.beginPath();
          c.arc(0, 0, 0.105, 0, tau);
          c.fillStyle = tone;
          c.fill();
          if (shape.blade) {
            for (const sign of [-1, 1]) c.fillRect(sign * (shape.width - 0.15) - 0.055, -0.09, 0.11, 0.18);
          }
        }
      }
      c.restore();
    }
    for (const pulse of race.pulses) {
      if (race.ticks - pulse.tick >= 16) continue;
      const age = (race.ticks - pulse.tick + alpha) / 16;
      c.beginPath();
      c.arc(pulse.x, pulse.y, pulse.radius + 1.7 * age, 0, tau);
      c.strokeStyle = '#84ffea';
      c.globalAlpha = 1 - age;
      c.lineWidth = 0.09 * (1 - age);
      c.stroke();
    }
    c.restore();

    for (const section of race.track.sections.slice(1)) {
      if (Math.abs(py(section.y - 3) - h / 2) < h / 2)
        this.ribbon('SECTION   ' + String(section.part + 1).padStart(2, '0'), py(section.y - 3), '#92e1d0');
    }
    const goal = py(race.track.goalY);
    if (goal < h + 40) {
      const unit = Math.max(6, s * 0.17);
      c.fillStyle = '#132032';
      c.fillRect(0, goal, w, unit * 2);
      c.fillStyle = '#f3d396';
      for (let i = 0; i < w / unit; i++) c.fillRect(unit * i, goal + unit * (i % 2), unit, unit);
      this.ribbon('F I N I S H', goal + unit * 2 + 25, '#f1cf8b');
    }

    const radius = 0.25 * s;
    const balls = this.sprites.filter((b) => {
      const visible = px(b.x) > -radius && px(b.x) < w + radius && py(b.y) > -radius && py(b.y) < h + radius;
      if (!visible) b.trail.length = 0;
      return visible;
    });
    for (const b of balls) {
      const x = px(b.x),
        y = py(b.y);
      const color = b.color;
      if (!waiting && ((!this.reduced && balls.length <= 12) || b === leader || b === rival)) {
        b.trail.push({ x: b.x, y: b.y });
        if (b.trail.length > 9) b.trail.shift();
        const tail = b.trail[0];
        const streak = c.createLinearGradient(px(tail.x), py(tail.y), x, y);
        streak.addColorStop(0, color + '00');
        streak.addColorStop(1, color + '80');
        c.beginPath();
        for (const p of b.trail) c.lineTo(px(p.x), py(p.y));
        c.lineWidth = radius * 0.9;
        c.strokeStyle = streak;
        c.stroke();
      } else {
        b.trail.length = 0;
      }
      const size = radius * 1.05;
      c.drawImage(this.marbles[b.id % colors.length], x - size, y - size, 2 * size, 2 * size);
      if (!waiting && playback.zoom > 1 && (b === leader || b === rival)) {
        c.save();
        c.globalAlpha = Math.min(1, playback.zoom - 1);
        c.strokeStyle = b === leader ? '#ffdb86' : '#79e7da';
        c.lineWidth = Math.max(1.5, radius * 0.055);
        c.beginPath();
        c.arc(x, y, radius * 1.13, 0, tau);
        c.stroke();
        c.restore();
      }
      if (waiting) {
        c.font = '800 ' + Math.min(21, radius * 0.59) + 'px ' + font;
        c.fillStyle = '#0c1724';
        c.textBaseline = 'middle';
        c.textAlign = 'center';
        c.fillText(b.label, x, y + radius * 0.07, radius * 1.78);
      }
    }
    if (waiting) {
      this.ribbon('S T A R T   G A T E', h * 0.09, '#edcf92');
      this.ribbon(
        countdown === Infinity ? '출발 대기' : '출발  ' + Math.ceil(countdown / 500),
        h * 0.91,
        '#edcf92',
      );
    } else this.labels(balls, leader, px, py, radius, goal);
    c.restore();
    drawMap(this, entities, waiting ? null : leader, dt);
  }

  ribbon(text, y, color) {
    const { ctx: c, w, h } = this;
    c.font = '600 ' + Math.max(13, h * 0.031) + 'px ' + font;
    c.textAlign = 'center';
    c.textBaseline = 'middle';
    c.fillStyle = color;
    const gap = c.measureText(text).width / 2 + 14;
    c.fillRect(w * 0.23, y, w * 0.27 - gap, 1);
    c.fillRect(w * 0.5 + gap, y, w * 0.27 - gap, 1);
    c.fillText(text, w * 0.5, y);
  }

  labels(balls, leader, px, py, r, goal) {
    const { ctx: c, w, h } = this;
    const size = leader.labelSize;
    c.font = '700 ' + size + 'px ' + font;
    c.textAlign = 'center';
    c.textBaseline = 'middle';
    const height = size + 9;
    const occupied = balls.map((b) => ({ x: px(b.x), y: py(b.y), w: r * 2, h: r * 2 }));
    const { bubbles, bladeY } = this.race;
    for (const { shape, position } of bubbles) {
      const size = 2 * shape.radius * this.camera.scale;
      occupied.push({ x: px(position.x), y: py(position.y), w: size, h: size });
    }
    if (bladeY != null) {
      occupied.push({ x: px(12.7), y: py(bladeY), w: 6 * this.camera.scale, h: 2 * this.camera.scale });
    }
    if (goal < h) occupied.push({ x: w / 2, y: goal + r, w, h: 2 * r });
    balls.sort((a, b) => (a === leader ? -1 : b === leader ? 1 : b.y - a.y));
    for (const b of balls) {
      const x = px(b.x),
        y = py(b.y);
      const width = Math.min(b.labelWidth, w * 0.22);
      const gold = b === leader;
      const ink = gold ? '#f9db94' : b.color;
      const direction = x > w / 2 ? -1 : 1;
      const positions = [
        [0, -r - height * 0.65],
        [0, r + height * 0.65],
      ];
      for (let i = 0; i < 5; i++) {
        const dx = direction * (width / 2 + r + 8);
        const dy = (i % 2 ? 1 : -1) * Math.ceil(i / 2) * height * 1.1;
        positions.push([dx, dy], [-dx, dy]);
      }
      for (const [u, v] of positions) {
        const a = x + u,
          bY = y + v;
        if (a - width / 2 < 0 || a + width / 2 > w || bY - height / 2 < 0 || bY + height / 2 > h) continue;
        if (
          occupied.some(
            (box) =>
              Math.abs(box.x - a) < (width + box.w) / 2 + 1 &&
              Math.abs(box.y - bY) < (height + box.h) / 2 + 1,
          )
        )
          continue;
        occupied.push({ x: a, y: bY, w: width, h: height });
        c.strokeStyle = ink + 'c0';
        c.lineWidth = 1.2;
        c.beginPath();
        c.moveTo(x, y);
        c.lineTo(a, bY);
        c.stroke();
        c.beginPath();
        c.roundRect(a - width / 2, bY - height / 2, width, height, 6);
        c.fillStyle = gold ? ink : '#0b1421e8';
        c.fill();
        c.stroke();
        c.fillStyle = gold ? '#172030' : '#ffffff';
        c.fillText(b.label, a, bY, width - 11);
        break;
      }
    }
  }
}
