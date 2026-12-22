import { capacity } from './collapse.js';

// Fixed simulation steps keep the same collision order at different display refresh rates.
export class BlackHole {
  constructor(count, limit, aspect, random = Math.random) {
    if (!Number.isInteger(count) || count < 2 || count > capacity ||
        !Number.isInteger(limit) || limit < 1 || limit >= count) throw new RangeError('참가 인원을 확인하세요.');
    this.limit = limit;
    this.time = 0;
    this.radius = 4;
    this.height = 720;
    this.width = this.height * aspect;
    this.max = Math.hypot(this.width, this.height) / 2;
    const cols = Math.ceil(Math.sqrt(count * aspect));
    const rows = Math.ceil(count / cols);
    const dx = this.width / cols, dy = this.height / rows;
    this.size = Math.min(22, dx * 0.34, dy * 0.34);
    const cells = [];
    for (let y = dy / 2; y < this.height; y += dy)
      for (let x = dx / 2; x < this.width; x += dx) cells.push({x, y});
    this.stars = Array.from({length:count}, (_, id) => {
      const {x,y} = cells.splice(Math.floor(random() * cells.length), 1)[0];
      const angle = random() * Math.PI * 2, speed = 72 + random() * 12;
      const vx = Math.cos(angle) * speed, vy = Math.sin(angle) * speed;
      // Keep the centre clear at launch, even on an odd-sized grid.
      const near = this.distance(x, y) < this.size + 8;
      return {id, x: near ? x + this.size + 10 : x, y, vx, vy};
    });
  }

  distance(x, y) {
    return Math.hypot(x - this.width / 2, y - this.height / 2);
  }

  get finished() { return this.stars.length === this.limit; }

  advance(seconds) {
    const lost = [];
    while (!this.finished && this.time + 1/60 <= seconds) {
      const previous = this.radius;
      this.time += 1/60;
      this.radius = 4 + (this.max - 4) * (this.time / 50) ** 2.7;
      const hits = [];
      for (const star of this.stars) {
        const before = this.distance(star.x, star.y) - previous - this.size;
        star.x += star.vx / 60;
        star.y += star.vy / 60;
        if (star.x < this.size || star.x > this.width - this.size) {
          star.x = 2 * (star.x < this.size ? this.size : this.width - this.size) - star.x;
          star.vx *= -1;
        }
        if (star.y < this.size || star.y > this.height - this.size) {
          star.y = 2 * (star.y < this.size ? this.size : this.height - this.size) - star.y;
          star.vy *= -1;
        }
        const after = this.distance(star.x, star.y) - this.radius - this.size;
        if (after <= 0) hits.push({id: star.id, at: before > 0 ? before / (before - after) : 0});
      }
      // Stop on the last required contact, even if two stars cross in one rendered frame.
      if (hits.length) {
        hits.sort((a,b) => a.at - b.at);
        for (const hit of hits.slice(0, this.stars.length - this.limit)) {
          this.stars.splice(this.stars.findIndex(s => s.id === hit.id), 1);
          lost.push(hit.id);
        }
      }
    }
    return lost;
  }
}
