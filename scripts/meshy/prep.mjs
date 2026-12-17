// Clean a Meshy GLB: weld, simplify to a triangle budget, normals, optional material colour.
// node prep.mjs in.glb out.glb --tris 12000 [--color r,g,b] [--rough 0.8]
import { NodeIO } from '@gltf-transform/core';
import { ALL_EXTENSIONS } from '@gltf-transform/extensions';
import { weld, simplify, normals, dedup, prune } from '@gltf-transform/functions';
import { MeshoptSimplifier } from 'meshoptimizer';
const [,, inp, out, ...rest] = process.argv;
const opt = (k, d) => { const i = rest.indexOf(k); return i >= 0 ? rest[i + 1] : d; };
const io = new NodeIO().registerExtensions(ALL_EXTENSIONS);
const doc = await io.read(inp);
const tris = () => doc.getRoot().listMeshes().flatMap(m => m.listPrimitives()).reduce((a, p) => a + (p.getIndices() ? p.getIndices().getCount() : p.getAttribute('POSITION').getCount()) / 3, 0);
const t0 = tris();
await MeshoptSimplifier.ready;
await doc.transform(weld(), simplify({ simplifier: MeshoptSimplifier, ratio: Math.min(1, +opt('--tris', 12000) / t0), error: 0.01, lockBorder: false }), normals({ overwrite: true }), dedup(), prune());
if (opt('--color')) {
  const [r, g, b] = opt('--color').split(',').map(Number);
  const m = doc.createMaterial('meshy-shaded').setBaseColorFactor([r, g, b, 1]).setRoughnessFactor(+opt('--rough', 0.8)).setMetallicFactor(0);
  for (const mesh of doc.getRoot().listMeshes()) for (const p of mesh.listPrimitives()) if (!p.getMaterial()) p.setMaterial(m);
}
await io.write(out, doc);
console.log('tris', Math.round(t0), '->', Math.round(tris()));
