// Bake a GLB to target size/orientation: node bake.mjs in.glb out.glb --len 0.16 [--head-neg-z] [--height 1]
import { NodeIO } from '@gltf-transform/core';
import { getBounds } from '@gltf-transform/functions';
const [,, inp, out, ...rest] = process.argv;
const opt = (k, d) => { const i = rest.indexOf(k); return i >= 0 ? rest[i + 1] : d; };
const io = new NodeIO().registerExtensions((await import('@gltf-transform/extensions')).ALL_EXTENSIONS);
const doc = await io.read(inp);
const scene = doc.getRoot().getDefaultScene() || doc.getRoot().listScenes()[0];
const b = getBounds(scene);
const size = b.max.map((v, i) => v - b.min[i]);
const centre = b.max.map((v, i) => (v + b.min[i]) / 2);
console.log('bounds size', size.map(v => v.toFixed(3)).join(' '));
const parent = doc.createNode('root');
for (const n of scene.listChildren()) { scene.removeChild(n); parent.addChild(n); }
scene.addChild(parent);
let k, rotY = 0;
if (opt('--len')) {
  // Long horizontal axis -> Z.
  const longX = size[0] > size[2];
  const len = +opt('--len');
  k = len / Math.max(size[0], size[2]);
  rotY = longX ? Math.PI / 2 : 0;
  if (rest.includes('--flip')) rotY += Math.PI;
} else k = +opt('--height', 1) / size[1];
const q = [0, Math.sin(rotY / 2), 0, Math.cos(rotY / 2)];
// translate so centre x/z = 0, base y = 0 (applied before rotation/scale): T*R*S*(p - c)
parent.setScale([k, k, k]).setRotation(q);
const c = [-centre[0], -b.min[1], -centre[2]];
// position = R*S*c
const cx = c[0] * k, cz = c[2] * k;
const rx = Math.cos(rotY) * cx + Math.sin(rotY) * cz, rz = -Math.sin(rotY) * cx + Math.cos(rotY) * cz;
parent.setTranslation([rx, c[1] * k, rz]);
await io.write(out, doc);
const b2 = getBounds(scene); console.log('new min', b2.min.map(v=>v.toFixed(3)).join(' '), 'max', b2.max.map(v=>v.toFixed(3)).join(' '));
