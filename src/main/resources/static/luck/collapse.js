export const side = 15;
export const capacity = side * side;
export const remaining = [198, 171, 144, 117, 90, 68, 50, 36, 23, 14, 7, 1];
export const roundMs = 5000;

function shuffled(values, random) {
  const result = [...values];
  for (let i = result.length - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1));
    [result[i], result[j]] = [result[j], result[i]];
  }
  return result;
}

// The board decides the entire next drop before showing any warning.
export class CollapseGame {
  constructor(rows, limit = 1, random = Math.random) {
    if (rows.length < 2 || rows.length > capacity) throw new RangeError('참가 인원은 2~225명입니다.');
    if (!Number.isInteger(limit) || limit < 1 || limit >= rows.length)
      throw new RangeError('종료 인원을 확인해 주세요.');
    this.random = random;
    this.limit = limit;
    this.tiles = new Set(Array.from({ length: capacity }, (_, i) => i));
    const cells = shuffled(this.tiles, random);
    this.balls = rows.map((row, id) => ({ ...row, id, cell: cells[id] }));
    this.round = 1;
    this.plan();
  }

  get finished() {
    return this.balls.length === this.limit;
  }

  plan() {
    const keep = Math.max(this.limit, remaining[this.round - 1]);
    const dropCount = this.tiles.size - keep;
    const occupied = new Set(this.balls.map((b) => b.cell));
    // Lock the warnings first. Once enough players would fall, only empty tiles may drop.
    let eliminationsLeft = this.balls.length - this.limit;
    this.dropping = new Set();
    for (const cell of shuffled(this.tiles, this.random)) {
      if (this.dropping.size === dropCount) break;
      if (occupied.has(cell)) {
        if (!eliminationsLeft) continue;
        eliminationsLeft--;
      }
      this.dropping.add(cell);
    }
  }

  advance() {
    if (this.finished) return;
    this.balls = this.balls.filter((b) => !this.dropping.has(b.cell));
    for (const cell of this.dropping) this.tiles.delete(cell);
    if (this.finished) return;

    // Reserve destinations simultaneously. With fewer vacancies, choose movers at random.
    const occupied = new Set(this.balls.map((b) => b.cell));
    const vacant = shuffled([...this.tiles].filter((cell) => !occupied.has(cell)), this.random);
    for (const ball of shuffled(this.balls, this.random)) {
      if (!vacant.length) break;
      ball.cell = vacant.pop();
    }
    this.round++;
    this.plan();
  }
}
