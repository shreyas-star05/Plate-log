// Tests for apps-script/Code.gs with in-memory fakes of the Apps Script services.
// Run: node --test apps-script/test/run.js
'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { makeEnv, ROOT } = require('./fakes.js');

const T = 't'.repeat(32);
const row = (id, extra = {}) => Object.assign({ row_id: id, meal_id: 'm1', item_id: 'i' + id, day: '2026-11-14', item: 'Chapati', food_id: 'chapati', kcal: 218.5, status: 'active' }, extra);
const plain = x => JSON.parse(JSON.stringify(x));

test('Log columns match the app (core Meals.kt LOG_COLUMNS)', () => {
  const kt = fs.readFileSync(path.join(ROOT, 'core/src/main/kotlin/com/microfoods/core/Meals.kt'), 'utf8');
  const block = kt.match(/val LOG_COLUMNS = listOf\(([\s\S]*?)\)/)[1];
  const cols = [...block.matchAll(/"([a-z_0-9]+)"/g)].map(m => m[1]);
  const { ctx } = makeEnv();
  assert.deepEqual(Array.from(vm.runInContext('LOG_COLUMNS', ctx)), cols);
});

test('a wrong or missing token is refused before anything runs', () => {
  const e1 = makeEnv({ TOKEN: 'secret-token-1234567890' });
  assert.equal(e1.post({ token: 'nope', action: 'ping' }).ok, false);
  const e2 = makeEnv({});
  assert.equal(e2.post({ token: '', action: 'ping' }).ok, false);
  assert.equal(e1.post({ token: 'secret-token-1234567890', action: 'ping' }).ok, true);
  assert.match(e1.post({ token: 'secret-token-1234567890', action: 'dance' }).error, /Unknown action/);
});

test('ping and the plain link say which version is deployed', () => {
  const env = makeEnv({ TOKEN: T });
  assert.deepEqual(env.post({ token: T, action: 'ping' }), { ok: true, app: 'micro-foods', version: 3, sheet: 'Micro Foods' });
  assert.equal(JSON.parse(env.ctx.doGet().s).version, 3);
});

test('the script no longer calls Gemini or Drive, so it needs no outside-request or Drive permission', () => {
  const code = fs.readFileSync(path.join(ROOT, 'apps-script', 'Code.gs'), 'utf8');
  assert.doesNotMatch(code, /UrlFetchApp|DriveApp/);
  const env = makeEnv({ TOKEN: T });
  assert.match(env.post({ token: T, action: 'analyze', image_b64: 'aGk=' }).error, /no longer reads photos/);
  assert.equal(env.calls.fetch.length, 0);
});

test('column letters', () => {
  const { ctx } = makeEnv();
  assert.equal(ctx.colLetter_(1), 'A'); assert.equal(ctx.colLetter_(26), 'Z'); assert.equal(ctx.colLetter_(27), 'AA'); assert.equal(ctx.colLetter_(31), 'AE');
  assert.equal(ctx.col_('day'), 'E'); assert.equal(ctx.col_('kcal'), 'S'); assert.equal(ctx.col_('status'), 'AB'); assert.equal(ctx.col_('weighed_g'), 'R');
});

test('setup makes every tab, headers, the day-type dropdown and formulas on the right columns', () => {
  const env = makeEnv({ TOKEN: T });
  assert.equal(env.post({ token: T, action: 'setup' }).ok, true);
  assert.deepEqual(Object.keys(env.sheets).sort(), ['Calibration', 'Daily totals', 'Days', 'Log', 'Targets', 'Weekly report']);
  assert.equal(env.sheets.Log.rows()[0].length, 31);
  assert.deepEqual(Array.from(env.sheets.Days.rows()[0]).slice(0, 5), ['day', 'day_type', 'weight_kg', 'notes', 'water_ml']);
  assert.deepEqual(Array.from(env.sheets.Days.validations['2,2'].list), ['Gym', 'Rest', 'Travel', 'Outside food', 'Festival']);
  assert.deepEqual(plain(env.sheets.Targets.rows()), [['target', 'per day'], ['kcal', 2300], ['protein_g', 175]]);
  const f = env.sheets['Daily totals'].formulas['1,1'];
  assert.match(f, /^=QUERY\(Log!A1:AE, "select E, sum\(S\), sum\(T\), sum\(U\), sum\(V\), sum\(W\), count\(A\) where AB = 'active' and H <> 'UNMATCHED'/);
  assert.match(env.sheets.Calibration.formulas['2,1'], /FILTER\(\{Log!E2:E, Log!G2:G, Log!H2:H, Log!R2:R, Log!P2:P, Log!M2:M, Log!N2:N, Log!O2:O\}, Log!R2:R<>"", Log!AB2:AB="active"\)/);
  // running setup again keeps existing data
  env.sheets.Log.put(2, 1, 'keep-me');
  env.post({ token: T, action: 'setup' });
  assert.equal(env.sheets.Log.get(2, 1), 'keep-me');
});

test('append writes rows by column name and never duplicates a row id', () => {
  const env = makeEnv({ TOKEN: T });
  const r1 = env.post({ token: T, action: 'append', rows: [row('a'), row('b', { kcal: 92.9, item: 'Dal' }), row('a')] });
  assert.deepEqual([r1.added, r1.skipped], [2, 1]);
  const log = env.sheets.Log;
  const hdr = log.rows()[0];
  assert.equal(log.getLastRow(), 3);
  assert.equal(log.get(3, hdr.indexOf('kcal') + 1), 92.9);
  assert.equal(log.get(3, hdr.indexOf('item') + 1), 'Dal');
  assert.equal(log.get(2, hdr.indexOf('weighed_g') + 1), '', 'missing fields are blank');
  const r2 = env.post({ token: T, action: 'append', rows: [row('b'), row('c')] });
  assert.deepEqual([r2.added, r2.skipped], [1, 1]);
  assert.deepEqual(Array.from(log.rows().slice(1).map(r => r[0])), ['a', 'b', 'c']);
});

test('append ignores photos the first app version queued (no Drive any more)', () => {
  const env = makeEnv({ TOKEN: T });
  const r = env.post({ token: T, action: 'append', rows: [row('a')], meals: [{ meal_id: 'm1', photo_b64: 'aGk=', mime: 'image/jpeg' }] });
  assert.equal(r.ok, true); assert.equal(r.added, 1); assert.equal(env.calls.files.length, 0);
});

test('a Sheet made by version 1 with fewer columns gets the missing ones added at the end', () => {
  const env = makeEnv({ TOKEN: T });
  env.ctx.setup_();
  const log = env.sheets.Log;
  log.cells[0] = log.cells[0].slice(0, 28);   // an older header: up to 'status'
  env.post({ token: T, action: 'append', rows: [row('a', { model: 'gemini-3.8-flash', app_version: '0.2.0' })] });
  const hdr = log.rows()[0];
  assert.equal(hdr.length, 31);
  assert.equal(log.get(2, hdr.indexOf('app_version') + 1), '0.2.0');
});

test('set_status marks edited and deleted rows; unknown ids come back as missing; bad statuses are refused', () => {
  const env = makeEnv({ TOKEN: T });
  env.post({ token: T, action: 'append', rows: [row('a'), row('b'), row('c')] });
  const r = env.post({ token: T, action: 'set_status', statuses: { a: 'replaced', c: 'deleted', zzz: 'deleted' } });
  assert.deepEqual([r.ok, r.updated, plain(r.missing)], [true, 2, ['zzz']]);
  const log = env.sheets.Log; const st = log.rows()[0].indexOf('status') + 1;
  assert.deepEqual([log.get(2, st), log.get(3, st), log.get(4, st)], ['replaced', 'active', 'deleted']);
  assert.match(env.post({ token: T, action: 'set_status', statuses: { b: 'eaten' } }).error, /Unknown status/);
  assert.equal(log.get(3, st), 'active');
  assert.deepEqual(plain(env.post({ token: T, action: 'set_status', statuses: {} })), { ok: true, updated: 0, missing: [] });
});

test('days are inserted once and updated in place', () => {
  const env = makeEnv({ TOKEN: T });
  env.post({ token: T, action: 'append', rows: [], days: [{ day: '2026-11-14', day_type: 'Gym' }] });
  env.post({ token: T, action: 'append', rows: [], days: [{ day: '2026-11-14', day_type: 'Gym', weight_kg: 84.2 }, { day: '2026-11-15', day_type: 'Rest' }] });
  assert.deepEqual(plain(env.sheets.Days.rows().slice(1).map(r => r.slice(0, 3))), [['2026-11-14', 'Gym', 84.2], ['2026-11-15', 'Rest', '']]);
});

test('Days columns match the app; an older Days tab gets the new ones and keeps your notes', () => {
  const kt = fs.readFileSync(path.join(ROOT, 'core/src/main/kotlin/com/microfoods/core/Body.kt'), 'utf8');
  const body = [...kt.slice(kt.indexOf('val BODY'), kt.indexOf('val WATCH')).matchAll(/Metric\("([a-z_]+)"/g)].map(m => m[1]);
  const env = makeEnv({ TOKEN: T });
  assert.deepEqual(Array.from(vm.runInContext('DAYS_COLUMNS', env.ctx)),
    ['day', 'day_type', 'weight_kg', 'notes', 'water_ml', ...body, 'steps', 'sleep_h', 'resting_hr', 'workout_min', 'trained', 'supplements']);
  // a Days tab made by version 2, with a note of yours
  const sh = env.ctx.SpreadsheetApp.getActive().insertSheet('Days');
  sh.getRange(1, 1, 2, 4).setValues([['day', 'day_type', 'weight_kg', 'notes'], ['2026-12-20', 'Gym', 84.6, 'knee hurt']]);
  env.post({ token: T, action: 'append', rows: [], days: [{ day: '2026-12-20', day_type: 'Gym', weight_kg: 84.2, water_ml: 2500, body_fat_pct: 24.1, steps: 9000 }] });
  const get = k => sh.get(2, sh.rows()[0].indexOf(k) + 1);
  assert.deepEqual([get('weight_kg'), get('notes'), get('water_ml'), get('body_fat_pct'), get('steps'), get('waist_cm')], [84.2, 'knee hurt', 2500, 24.1, 9000, '']);
  // removed on the phone = blank here
  env.post({ token: T, action: 'append', rows: [], days: [{ day: '2026-12-20', day_type: 'Gym' }] });
  assert.deepEqual([get('weight_kg'), get('notes'), get('water_ml')], ['', 'knee hurt', '']);
});

test('weekly summary arithmetic: quick adds and AI estimates count, replaced and unmatched rows do not', () => {
  const { ctx } = makeEnv();
  const log = [
    // Mon 9th..Sun 15th Nov 2026.
    row('1', { day: '2026-11-10', slot: 'Lunch', item: 'Chapati', kcal: 1200, protein_g: 80, confidence: 0.9 }),
    row('2', { day: '2026-11-10', slot: 'Dinner', item: 'Dal', kcal: 1100, protein_g: 100, confidence: 0.4 }),
    row('3', { day: '2026-11-12', slot: 'Lunch', item: 'Chapati', kcal: 1300, protein_g: 90, confidence: 0.8 }),
    row('3q', { day: '2026-11-12', slot: 'Lunch', item: 'Office thali', food_id: 'QUICK_ADD', kcal: 300, protein_g: 20, confidence: 1 }),
    row('3e', { day: '2026-11-12', slot: 'Lunch', item: 'Thalipeeth', food_id: 'AI_ESTIMATE', kcal: 200, protein_g: 10, confidence: 0.6 }),
    row('4', { day: '2026-11-12', slot: 'Lunch', item: 'Pickle', food_id: 'UNMATCHED', kcal: 0, protein_g: 0 }),
    row('5', { day: '2026-11-12', slot: 'Lunch', item: 'Chapati', kcal: 999, protein_g: 99, status: 'replaced' }),
    row('5d', { day: '2026-11-12', slot: 'Lunch', item: 'Chapati', kcal: 999, protein_g: 99, status: 'deleted' }),
    row('6', { day: '2026-11-08', slot: 'Lunch', item: 'Old', kcal: 5000, protein_g: 1 })
  ];
  const days = [
    { day: '2026-11-08', day_type: 'Rest', weight_kg: 85.0 },
    { day: '2026-11-10', day_type: 'Gym', weight_kg: '' },
    { day: '2026-11-12', day_type: 'Rest', weight_kg: 84.4 }
  ];
  const s = ctx.weekSummary_(log, days, '2026-11-15', 2300, 175);
  assert.equal(s.start, '2026-11-09'); assert.equal(s.end, '2026-11-15');
  assert.equal(s.daysLogged, 2);
  assert.equal(s.avgKcal, 2050); assert.equal(s.avgProtein, 150);
  assert.equal(s.kcalDaysOnTarget, 1, '2300 is on target, 1800 is 22% under');
  assert.equal(s.proteinDaysOnTarget, 1);
  assert.equal(s.gymAvgKcal, 2300); assert.equal(s.restAvgKcal, 1800);
  assert.deepEqual(plain(s.proteinBySlot), { Lunch: 100, Dinner: 50 });
  assert.deepEqual(plain(s.topFoods), [['Chapati', 2500], ['Dal', 1100], ['Office thali', 300], ['Thalipeeth', 200]]);
  assert.equal(s.unmatched, 1); assert.equal(s.lowConfidence, 1);
  assert.equal(s.weightNow, 84.4); assert.equal(s.weightBefore, 85.0);
  assert.equal(s.water, null, 'no water column in the rows');
  const s2 = ctx.weekSummary_(log, [{ day: '2026-11-10', water_ml: 2000, steps: 6000, body_fat_pct: 24.5 }, { day: '2026-11-12', water_ml: 3000, steps: '' }, { day: '2026-11-01', water_ml: 9999 }], '2026-11-15', 2300, 175);
  assert.deepEqual([s2.water, s2.steps, s2.sleep, s2.bodyFat], [2500, 6000, null, 24.5]);
});

test('weekly report writes a block to the tab and emails it; triggers are installed once', () => {
  const env = makeEnv({ TOKEN: T });
  env.ctx.setup_();
  env.sheets.Log.getRange(2, 1, 1, 31).setValues([env.sheets.Log.rows()[0].map(h => ({ row_id: 'x', day: new Date().toISOString().slice(0, 10), item: 'Chapati', food_id: 'chapati', kcal: 300, protein_g: 9, status: 'active', slot: 'Lunch', confidence: 0.9 })[h] ?? '')]);
  env.ctx.weeklyReport();
  assert.equal(env.calls.mail.length, 1);
  assert.match(env.calls.mail[0].body, /Average: 300 kcal, 9 g protein/);
  assert.match(env.sheets['Weekly report'].get(1, 1), /^Micro Foods week/);
  env.ctx.installTriggers(); env.ctx.installTriggers();
  assert.equal(env.calls.triggers.length, 1);
  assert.deepEqual([env.calls.triggers[0].day, env.calls.triggers[0].h], ['SUNDAY', 21]);
});

test('weekly report still fills the tab when Gmail permission is missing', () => {
  const env = makeEnv({ TOKEN: T });
  env.ctx.MailApp.sendEmail = () => { throw new Error('You do not have permission to call MailApp.sendEmail'); };
  env.ctx.setup_();
  const s = env.ctx.weeklyReport();
  assert.equal(s.daysLogged, 0);
  assert.match(env.sheets['Weekly report'].get(1, 1), /^Micro Foods week/);
  assert.ok(env.calls.logs.some(l => /not emailed/.test(l)));
});

test('first-time setup creates a 40-character token and logs it', () => {
  const env = makeEnv({});
  env.ctx.firstTimeSetup();
  assert.equal(env.store.TOKEN.length, 40);
  assert.ok(env.calls.logs.some(l => l.includes(env.store.TOKEN)));
});
