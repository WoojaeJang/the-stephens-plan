// Build only the MIT physics and stage modules. The projector uses its own local UI.
import { build } from 'esbuild';
import { copyFile, mkdir, readFile, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';

const output = fileURLToPath(new URL('../../src/main/resources/static/luck/vendor/', import.meta.url));
const box = 'node_modules/box2d-wasm/';
await mkdir(output, { recursive: true });
await build({
  stdin: {
    contents: `export { Box2dPhysics } from 'roulette/src/physics-box2d.ts';
               export { stages } from 'roulette/src/data/maps.ts';`,
    resolveDir: process.cwd(),
  },
  // Keep WASM URLs relative to their JS loader for offline use.
  plugins: [
    {
      name: 'local-box2d',
      setup(b) {
        b.onResolve({ filter: /^box2d-wasm$/ }, () => ({ path: './entry.js', external: true }));
      },
    },
  ],
  banner: { js: '/*! LazyGyu MIT + Box2D. See NOTICES.txt. */' },
  bundle: true,
  format: 'esm',
  minify: true,
  outfile: output + 'engine.js',
});
for (const name of ['entry.js', 'Box2D.js', 'Box2D.simd.js', 'Box2D.wasm', 'Box2D.simd.wasm'])
  await copyFile(box + 'dist/es/' + name, output + name);
const notices = [
  'https://github.com/lazygyu/roulette @ 29d0d277a2163c3ade52057634be8f310c37b2bb',
  await readFile('node_modules/roulette/LICENSE', 'utf8'),
  'https://github.com/Birch-san/box2d-wasm @ 7.0.0',
  await readFile(box + 'LICENSE.zlib.txt', 'utf8'),
  await readFile(box + 'LICENSE.wasm-feature-detect.Apache.txt', 'utf8'),
];
await writeFile(output + 'NOTICES.txt', notices.join('\n\n'));
