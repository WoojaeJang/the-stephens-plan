import { stepMs } from './race.js';

// Scale the playback clock, leaving the 10 ms physics step and countdown unchanged.
const playbackRate = 1.12;

// Distances are in course units from the *last* finish line. The short third
// course needs a long run-in, while the last two linked courses already run long.
const profiles = [
  { slowFrom: 39, fullAt: 12, zoomFrom: 19, budgetMs: 16000 },
  { slowFrom: 28, fullAt: 6, zoomFrom: 18, budgetMs: 16000 },
  { slowFrom: 85, fullAt: 60, zoomFrom: 30, budgetMs: 29000 },
  { slowFrom: 60, fullAt: 20, zoomFrom: 68, budgetMs: 10000 },
];
const linked = {
  1: { slowFrom: 5.5, fullAt: 1.5, zoomFrom: 13, budgetMs: 6000 },
  2: { slowFrom: 20, fullAt: 6, zoomFrom: 23, budgetMs: 6000 },
  3: { slowFrom: 24, fullAt: 6, zoomFrom: 55, budgetMs: 4000 },
};

export function smooth(t) {
  const x = Math.max(0, Math.min(1, t));
  return x * x * (3 - 2 * x);
}

// Race.step always advances Box2D by 10 ms and decides the winner before painting.
export class Playback {
  constructor(race) {
    this.race = race;
    const sections = race.track.sections;
    const last = sections.at(-1);
    this.profile = (sections.length > 1 ? linked : profiles)[last.part];
    this.opening = sections.length === 1 && last.part === 1;
    this.bestY = race.leader.y;
    this.pendingMs = 0;
    this.deferredMs = 0;
    this.frameMs = 0;
    this.extraMs = 0;
    // Keep the long relay from stretching as much as the four short races.
    this.cruiseMs = stepMs * (sections.length === 1 ? 1.35 : sections.length === 2 ? 1.24 : 1.1);
    this.intervalMs = this.cruiseMs;
    this.zoom = 1;
  }

  advance(deltaMs) {
    // Spread an isolated stall over several frames instead of jumping up to
    // 100 ms on the next paint. Bound the debt so a 24 Hz projector keeps pace.
    const elapsed = deltaMs + this.deferredMs;
    const budget = Math.min(1000 / 30, deltaMs * 1.2);
    this.deferredMs = Math.min(67, Math.max(0, elapsed - budget));
    this.frameMs = elapsed - this.deferredMs;
    this.pendingMs += this.frameMs * playbackRate;
    const { race, profile } = this;
    const { slowFrom, fullAt, zoomFrom, budgetMs } = profile;
    while (this.pendingMs >= this.intervalMs && !race.winner) {
      this.pendingMs -= this.intervalMs;
      this.extraMs += this.intervalMs - this.cruiseMs;
      race.step();
      // A bounce should not restart the zoom or repeatedly trigger slow motion.
      this.bestY = Math.max(this.bestY, race.leader.depth ?? race.leader.y);
      const left = race.track.goalY - this.bestY;
      let approach = smooth((slowFrom - left) / (slowFrom - fullAt));
      // Keep the first impact visible for a beat in the standalone BubblePop draw.
      if (this.opening && race.bladeY != null) {
        const y = this.bestY - race.bladeY;
        const scatter = smooth((y + 5) / 4) * smooth((9 - y) / 4);
        approach = Math.max(approach, 0.44 * scatter);
      }
      // Ease back to normal if marbles get stuck near the exit.
      const remaining = smooth((budgetMs - this.extraMs) / (budgetMs * 0.2));
      this.intervalMs = this.cruiseMs + (5 * stepMs - this.cruiseMs) * approach * remaining;
      this.zoom = 1 + 3 * smooth(1 - left / zoomFrom);
    }
  }

  get alpha() {
    return this.race.winner ? 1 : this.pendingMs / this.intervalMs;
  }
}
