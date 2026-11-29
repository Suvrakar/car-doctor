#!/usr/bin/env node
// Review vehicle models that users suggested in the app.
//
// Setup (once):
//   cd tools/models-admin && npm install
//   Firebase console → Project settings → Service accounts → Generate new private key
//   export GOOGLE_APPLICATION_CREDENTIALS=/path/to/key.json   (never commit this file)
//
// Use:
//   node models_admin.mjs list                 pending suggestions, same model from many users grouped
//   node models_admin.mjs approve <n> [--brand B] [--model M] [--id preset_id]
//                                              publish suggestion group <n> from the last `list`
//                                              (optionally with a corrected spelling)
//   node models_admin.mjs reject <n>           mark the group rejected (stays only on those phones)
//   node models_admin.mjs hide <preset_id>     withdraw an approved model from everyone's catalogue
//
// Approved models go to `models/{presetId}`; every phone pulls changes since its last sync and links
// vehicles that used the same brand + model automatically.

import { initializeApp, applicationDefault } from 'firebase-admin/app';
import { getFirestore, FieldValue } from 'firebase-admin/firestore';
import { readFileSync, writeFileSync, existsSync } from 'node:fs';

initializeApp({ credential: applicationDefault() });
const db = getFirestore();
const LAST = new URL('./.last-list.json', import.meta.url);

const key = (s) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
const slug = (s) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '');

async function pendingGroups() {
  const snap = await db.collection('model_submissions').where('status', '==', 'pending').get();
  const groups = new Map();
  snap.forEach((d) => {
    const s = d.data();
    const k = `${s.templateId}|${key(s.brand)}|${key(s.model)}`;
    const g = groups.get(k) ?? { templateId: s.templateId, brand: s.brand, model: s.model, energy: s.energy ?? null, ids: [], first: s.created };
    g.ids.push(d.id);
    groups.set(k, g);
  });
  return [...groups.values()].sort((a, b) => b.ids.length - a.ids.length);
}

function arg(name) {
  const i = process.argv.indexOf(`--${name}`);
  return i > 0 ? process.argv[i + 1] : undefined;
}

function group(n) {
  if (!existsSync(LAST)) throw new Error('Run `list` first.');
  const g = JSON.parse(readFileSync(LAST, 'utf8'))[Number(n) - 1];
  if (!g) throw new Error(`No group ${n} in the last list.`);
  return g;
}

async function setStatus(ids, status) {
  const batch = db.batch();
  ids.forEach((id) => batch.update(db.collection('model_submissions').doc(id), { status, reviewed: FieldValue.serverTimestamp() }));
  await batch.commit();
}

const [cmd, target] = process.argv.slice(2);
switch (cmd) {
  case 'list': {
    const groups = await pendingGroups();
    writeFileSync(LAST, JSON.stringify(groups));
    if (!groups.length) console.log('No pending suggestions.');
    groups.forEach((g, i) => console.log(`${String(i + 1).padStart(3)}. [${g.templateId}] ${g.brand} ${g.model}  ×${g.ids.length}${g.energy ? `  (${g.energy})` : ''}`));
    break;
  }
  case 'approve': {
    const g = group(target);
    const brand = arg('brand') ?? g.brand;
    const model = arg('model') ?? g.model;
    const id = arg('id') ?? `${slug(brand)}_${slug(model)}`;
    const doc = { templateId: g.templateId, brand, model, updated: FieldValue.serverTimestamp(), source: 'community' };
    if (g.energy) doc.energyType = g.energy;
    await db.collection('models').doc(id).set(doc);
    await setStatus(g.ids, 'approved');
    console.log(`Published models/${id}: ${brand} ${model} (${g.templateId}); ${g.ids.length} suggestion(s) approved.`);
    break;
  }
  case 'reject': {
    const g = group(target);
    await setStatus(g.ids, 'rejected');
    console.log(`Rejected ${g.brand} ${g.model} (${g.ids.length} suggestion(s)).`);
    break;
  }
  case 'hide': {
    if (!target) throw new Error('hide <preset_id>');
    await db.collection('models').doc(target).update({ hidden: true, updated: FieldValue.serverTimestamp() });
    console.log(`Hidden models/${target}; phones drop it on their next sync.`);
    break;
  }
  default:
    console.log(readFileSync(new URL(import.meta.url), 'utf8').split('\n').filter((l) => l.startsWith('//')).map((l) => l.slice(3)).join('\n'));
}
