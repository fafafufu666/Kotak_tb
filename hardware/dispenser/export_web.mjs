// Converts step/assembled.step into the mesh files the virtual dispenser page loads
// (relay/web/aset/model.bin + parts.json). Taken from fafafufu666/kotaktb_site (tools/convert-step.mjs).
// Run after changing the model, from this folder:
//   npm i --no-save occt-import-js@0.0.23
//   node export_web.mjs step/assembled.step ../../relay/web/aset
import fs from 'node:fs';
import path from 'node:path';
import occtimportjs from 'occt-import-js';

const [, , stepPath, outDir] = process.argv;
const occt = await occtimportjs();
const result = occt.ReadStepFile(new Uint8Array(fs.readFileSync(stepPath)), {
  linearUnit: 'millimeter',
  linearDeflectionType: 'bounding_box_ratio',
  linearDeflection: 0.0008,
  angularDeflection: 0.3,
});
if (!result.success) throw new Error(`STEP import failed: ${stepPath}`);

// A few solids carry no name in the STEP file; they appear in this order inside their group.
const UNNAMED = { electronics: ['stepper_28BYJ-48', 'motor_shaft'] };

// Map mesh index -> group name (printed / electronics / hardware / pouches).
const groupOf = {};
(function walk(node, group) {
  node.meshes.forEach((i) => (groupOf[i] = group || node.name));
  node.children.forEach((c) => walk(c, c.children.length || c.meshes.length ? (c.meshes.length ? c.name : '') || group : group));
})(result.root, '');

const chunks = [];
let offset = 0;
const push = (typed) => {
  const buf = Buffer.from(typed.buffer, typed.byteOffset, typed.byteLength);
  chunks.push(buf);
  const start = offset;
  offset += buf.byteLength;
  return { offset: start, length: typed.length };
};
const bounds = (pos) => {
  const min = [Infinity, Infinity, Infinity], max = [-Infinity, -Infinity, -Infinity];
  for (let k = 0; k < pos.length; k += 3)
    for (let a = 0; a < 3; a++) { min[a] = Math.min(min[a], pos[k + a]); max[a] = Math.max(max[a], pos[k + a]); }
  return { min, max };
};

const unnamedIdx = {};
const parts = result.meshes.map((m, i) => {
  const group = groupOf[i] || 'other';
  let name = m.name?.trim();
  if (!name) {
    const k = (unnamedIdx[group] = (unnamedIdx[group] ?? -1) + 1);
    name = UNNAMED[group]?.[k] ?? `${group}_part_${k + 1}`;
  }
  const pos = new Float32Array(m.attributes.position.array);
  return {
    id: i, name, group,
    color: m.color ?? null,
    faces: m.brep_faces?.length ?? 0,
    triangles: m.index.array.length / 3,
    bbox: bounds(pos),
    position: push(pos),
    normal: push(new Float32Array(m.attributes.normal.array)),
    index: push(new Uint32Array(m.index.array)),
  };
});

fs.mkdirSync(outDir, { recursive: true });
fs.writeFileSync(path.join(outDir, 'model.bin'), Buffer.concat(chunks));
fs.writeFileSync(path.join(outDir, 'parts.json'), JSON.stringify({ source: path.basename(stepPath), units: 'mm', parts }, null, 1));
console.log(`Wrote ${parts.length} parts, ${(offset / 1024).toFixed(0)} KiB of geometry to ${outDir}`);
