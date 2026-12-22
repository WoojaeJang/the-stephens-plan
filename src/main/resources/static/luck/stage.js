import { Box2dPhysics, stages } from './vendor/engine.js';
import { Race, course } from './race.js';
import { Painter, ballColor } from './painter.js';
import { Playback } from './motion.js';

const painter = new Painter(document.querySelector('canvas'));
let playback, progress, finish, animation;
let previous, countdown, lastCount, lastPct, standings, nextReport, first;

function frame(now) {
  // Step fixed simulation time even on low-refresh projectors. Never fast-forward a hidden tab.
  const delta = Math.min(100, Math.max(0, now - previous));
  previous = now;
  countdown -= delta;
  // The gate is motionless between countdown digits.
  if (countdown > 0) {
    const digit = Math.ceil(countdown / 500);
    if (lastCount === digit) {
      animation = requestAnimationFrame(frame);
      return;
    }
    lastCount = digit;
  } else playback.advance(Math.min(delta, -countdown));
  const { race } = playback;
  const fraction = (playback.bestY - 4.5) / (race.track.goalY - 4.5);
  const pct = race.winner ? 100 : Math.min(99, Math.floor(fraction * 100));
  if (pct !== lastPct) progress((lastPct = pct));
  if (standings && countdown <= 0 && (first !== race.leader || now >= nextReport || race.winner)) {
    first = race.leader;
    nextReport = now + 150;
    standings(race.topFive().map(({ id, label }) => ({ label, color: ballColor(id) })));
  }
  painter.draw(playback, delta, countdown);
  if (race.winner) finish(race.winner.token);
  else animation = requestAnimationFrame(frame);
}
window.luck = {
  async prepare(index, rows, onProgress, onStandings) {
    const physics = new Box2dPhysics();
    await physics.init();
    const race = new Race(physics, course(stages, index, rows.length), rows);
    playback = new Playback(race);
    progress = onProgress;
    standings = onStandings;
    nextReport = 0;
    painter.draw(playback, 0, Infinity);
    return race.balls.length;
  },
  start(done) {
    if (finish || !playback) return;
    finish = done;
    playback.race.start();
    previous = performance.now();
    countdown = 1500;
    animation = requestAnimationFrame(frame);
  },
};
window.addEventListener('resize', () => {
  painter.size();
  lastCount = undefined;
  if (playback && !finish) painter.draw(playback, 0, Infinity);
});
window.addEventListener('pagehide', () => cancelAnimationFrame(animation));
