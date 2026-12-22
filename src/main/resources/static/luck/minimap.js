// Project the entire course, including joined sections, into a fixed left rail.
export function drawMap(view, entities, leader, dt) {
  const { ctx: c, camera, inset, w, h, race, sprites } = view;
  const pad = inset * 0.074;
  const width = inset - 2 * pad;
  const top = Math.min(46, h * 0.08);
  const height = h - top * 1.6;
  const sx = width / 27;
  const sy = height / race.track.goalY;
  const px = (x) => inset / 2 + (x - 13) * sx;
  const py = (y) => top + y * sy;
  const dot = (c, x, y, radius, color) => {
    c.beginPath();
    c.arc(px(x), py(y), radius, 0, Math.PI * 2);
    c.fillStyle = color;
    c.fill();
  };

  function paintCourse(c) {
    c.save();
    c.fillStyle = '#0a1626';
    c.fillRect(0, 0, inset, h);
    c.fillStyle = '#34485c';
    c.fillRect(inset - 1, 0, 1, h);
    c.textAlign = 'center';
    c.fillStyle = '#e5c17b';
    c.font = '600 ' + Math.min(17, inset * 0.1) + 'px "Segoe UI", sans-serif';
    c.fillText('M A P', inset / 2, top * 0.65);
    c.fillStyle = '#112335';
    c.fillRect(pad, top, width, height);
    const tile = width / 26;
    c.fillStyle = '#d5bc89';
    for (let i = 0; i < 26; ++i) c.fillRect(pad + i * tile, top + height + (i % 2) * tile, tile, tile);

    c.beginPath();
    c.rect(pad, top, width, height);
    c.clip();
    c.strokeStyle = '#819ab2';
    c.lineWidth = Math.max(1, sx * 0.25);
    for (const { x, y, shape, angle } of entities) {
      if (shape.type === 'polyline') {
        c.beginPath();
        for (const [dx, dy] of shape.points) c.lineTo(px(x + dx), py(y + dy));
        c.stroke();
      } else if (shape.type === 'box') {
        c.save();
        c.translate(px(x), py(y));
        c.scale(sx, sy);
        c.rotate(angle + (shape.rotation ?? 0));
        c.fillStyle = shape.height > 20 ? '#526e85' : '#cda66e';
        const a = Math.max(0.16, shape.width);
        const b = Math.max(0.16, shape.height);
        c.fillRect(-a, -b, 2 * a, 2 * b);
        c.restore();
      } else {
        dot(c, x, y, Math.max(0.8, Math.min(sx, sy) * shape.radius), shape.pop ? '#77f2e0' : '#558998');
      }
    }
    for (const section of race.track.sections.slice(1)) {
      c.fillStyle = '#e5c17b';
      for (const x of [pad, pad + width - 7]) c.fillRect(x, py(section.y - 3), 7, 2);
    }
    c.restore();
  }

  // The small obstacle layer can be a fraction of a second behind. Always draw
  // the viewport and every marble from this frame's interpolated positions.
  if (!view.mapLayer) {
    const tile = document.createElement('canvas');
    tile.width = Math.ceil((view.canvas.width * inset) / (w + inset));
    tile.height = view.canvas.height;
    view.mapLayer = tile;
    view.mapAge = Infinity;
  }
  const layer = view.mapLayer;
  view.mapAge += dt;
  if (view.mapAge >= 100) {
    const context = layer.getContext('2d', { alpha: false });
    context.setTransform(layer.width / inset, 0, 0, layer.height / h, 0, 0);
    paintCourse(context);
    view.mapAge = 0;
  }
  c.drawImage(layer, 0, 0, inset, h);
  c.save();
  c.beginPath();
  c.rect(pad, top, width, height);
  c.clip();

  const frameW = (w / camera.scale) * sx;
  const frameH = Math.max(7, (h / camera.scale) * sy);
  const left = px(camera.x) - frameW / 2;
  const upper = py(camera.y) - frameH / 2;
  c.fillStyle = '#f4cf7620';
  c.fillRect(left, upper, frameW, frameH);
  c.lineWidth = 1.4;
  c.strokeStyle = '#f0ce8f';
  c.strokeRect(left, upper, frameW, frameH);

  const r = Math.max(1.5, Math.min(3.5, sx * 0.47));
  for (const b of sprites) dot(c, b.x, b.y, r, b.color);
  if (leader) {
    dot(c, leader.x, leader.y, r + 2.8, '#071523');
    c.strokeStyle = '#ffdb86';
    c.lineWidth = 2;
    c.stroke();
    dot(c, leader.x, leader.y, r, leader.color);
  }
  c.restore();
}
