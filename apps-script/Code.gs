/**
 * Micro Foods backend: an Apps Script bound to your Google Sheet. Version 3.
 *
 * The app reads photos with Gemini itself (your key stays on the phone), so this script only needs your Sheet:
 *  - append:     writes confirmed rows to the Log tab. Each row carries a UUID made on the phone, and rows
 *                already in the Sheet are skipped, so retries from the offline queue never duplicate.
 *  - set_status: marks rows of a meal you edited ("replaced") or deleted ("deleted") on the phone. Totals and the
 *                weekly report count only "active" rows.
 *  - weeklyReport: runs Sunday 21:00 IST, writes the Weekly report tab and emails you the summary.
 *
 * First time: run firstTimeSetup() from the editor (Run menu). It creates the tabs, the token and the Sunday
 * trigger, and prints the token. Updating from an older version: paste this file over the old one, Save, then
 * Deploy > Manage deployments > pencil > Version: New version > Deploy (the web app link stays the same).
 *
 * Asks for access to this one Sheet only, never your other files.
 * @OnlyCurrentDoc
 */

var VERSION = 3;

// Same order as Meal.LOG_COLUMNS in the app (a test in the repo checks they match).
var LOG_COLUMNS = [
  'row_id', 'meal_id', 'item_id', 'logged_at', 'day', 'slot', 'item', 'food_id', 'source', 'qty', 'unit',
  'ai_qty', 'ai_grams', 'ai_grams_nohint', 'ai_unit_grams', 'grams', 'grams_source', 'weighed_g',
  'kcal', 'protein_g', 'carbs_g', 'fat_g', 'fibre_g', 'addon_for', 'confidence', 'hint', 'photo_url',
  'status', 'model', 'db_version', 'app_version'
];
// Same as DayNote.SHEET_COLUMNS in the app. 'notes' is yours: the app never writes to it.
var DAYS_COLUMNS = [
  'day', 'day_type', 'weight_kg', 'notes', 'water_ml', 'body_fat_pct', 'muscle_kg', 'muscle_pct', 'body_water_pct', 'visceral_fat',
  'bmr_kcal', 'bone_kg', 'protein_pct', 'body_age', 'waist_cm', 'steps', 'sleep_h', 'resting_hr', 'workout_min', 'trained', 'supplements'
];
var DAY_TYPES = ['Gym', 'Rest', 'Travel', 'Outside food', 'Festival'];
var STATUSES = ['active', 'replaced', 'deleted'];
var TABS = { log: 'Log', days: 'Days', daily: 'Daily totals', targets: 'Targets', calib: 'Calibration', weekly: 'Weekly report' };

// ---------------------------------------------------------------- web endpoints

function doGet() {
  return json_({ ok: true, app: 'micro-foods', version: VERSION });
}

function doPost(e) {
  try {
    var req = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    var token = prop_('TOKEN');
    if (!token || req.token !== token) return json_({ ok: false, error: 'Wrong token. Copy it again from the script log.' });
    switch (req.action) {
      case 'ping': return json_({ ok: true, app: 'micro-foods', version: VERSION, sheet: SpreadsheetApp.getActive().getName() });
      case 'setup': setup_(); return json_({ ok: true, version: VERSION });
      case 'append': return json_(append_(req));
      case 'set_status': return json_(setStatus_(req));
      case 'analyze': return json_({ ok: false, error: 'This script no longer reads photos: the app does it with your Gemini key.' });
      default: return json_({ ok: false, error: 'Unknown action: ' + req.action });
    }
  } catch (err) {
    return json_({ ok: false, error: String((err && err.message) || err) });
  }
}

function json_(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

function prop_(k) {
  return PropertiesService.getScriptProperties().getProperty(k);
}

// ---------------------------------------------------------------- append

function append_(req) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var ss = SpreadsheetApp.getActive();
    var log = logSheet_(ss);
    var header = log.getRange(1, 1, 1, log.getLastColumn()).getValues()[0];
    var idCol = header.indexOf('row_id');
    var last = log.getLastRow();
    var seen = {};
    if (last > 1) log.getRange(2, idCol + 1, last - 1, 1).getValues().forEach(function (r) { seen[r[0]] = true; });

    var fresh = [];
    var skipped = 0;
    (req.rows || []).forEach(function (row) {
      if (!row.row_id || seen[row.row_id]) { skipped++; return; }
      seen[row.row_id] = true;
      fresh.push(header.map(function (h) { var v = row[h]; return v === undefined || v === null ? '' : v; }));
    });
    if (fresh.length) log.getRange(last + 1, 1, fresh.length, header.length).setValues(fresh);

    var daysSaved = upsertDays_(ss, req.days || []);
    return { ok: true, added: fresh.length, skipped: skipped, days: daysSaved, version: VERSION };
  } finally {
    lock.releaseLock();
  }
}

/** The Log tab, with every column the app sends (older Sheets get new columns added at the end). */
function logSheet_(ss) {
  var log = ss.getSheetByName(TABS.log) || setup_().log;
  if (log.getLastRow() === 0) log.getRange(1, 1, 1, LOG_COLUMNS.length).setValues([LOG_COLUMNS]);
  var header = log.getRange(1, 1, 1, log.getLastColumn()).getValues()[0];
  var missing = LOG_COLUMNS.filter(function (c) { return header.indexOf(c) < 0; });
  if (missing.length) log.getRange(1, header.length + 1, 1, missing.length).setValues([missing]);
  return log;
}

/**
 * Marks rows by id: {statuses: {row_id: 'replaced' | 'deleted' | 'active'}}. Ids not in the Sheet yet are
 * reported back as missing, so the app can try again after the rows arrive.
 */
function setStatus_(req) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var want = req.statuses || {};
    var log = logSheet_(SpreadsheetApp.getActive());
    var header = log.getRange(1, 1, 1, log.getLastColumn()).getValues()[0];
    var idCol = header.indexOf('row_id') + 1;
    var stCol = header.indexOf('status') + 1;
    var last = log.getLastRow();
    var ids = last > 1 ? log.getRange(2, idCol, last - 1, 1).getValues() : [];
    var updated = 0;
    var found = {};
    ids.forEach(function (r, i) {
      var st = want[r[0]];
      if (st === undefined) return;
      if (STATUSES.indexOf(st) < 0) throw new Error('Unknown status: ' + st);
      log.getRange(i + 2, stCol).setValue(st);
      found[r[0]] = true;
      updated++;
    });
    var missing = Object.keys(want).filter(function (k) { return !found[k]; });
    return { ok: true, updated: updated, missing: missing };
  } finally {
    lock.releaseLock();
  }
}

function upsertDays_(ss, days) {
  if (!days.length) return 0;
  var sh = ss.getSheetByName(TABS.days) || setup_().days;
  var header = daysHeader_(sh);
  var last = sh.getLastRow();
  var existing = last > 1 ? sh.getRange(2, 1, last - 1, 1).getValues().map(function (r) { return dayKey_(r[0]); }) : [];
  days.forEach(function (d) {
    var i = existing.indexOf(d.day);
    var at = i >= 0 ? i + 2 : sh.getLastRow() + 1;
    var row = sh.getRange(at, 1, 1, header.length).getValues()[0];
    // the app's columns are replaced (a value you removed on the phone becomes blank); 'notes' and your own columns stay
    header.forEach(function (h, c) {
      if (h === 'notes' || DAYS_COLUMNS.indexOf(h) < 0) return;
      row[c] = d[h] === undefined || d[h] === null ? '' : d[h];
    });
    sh.getRange(at, 1, 1, header.length).setValues([row]);
    if (i < 0) existing.push(d.day);
  });
  return days.length;
}

/** The Days tab's header, with any new columns added at the end. */
function daysHeader_(sh) {
  if (sh.getLastRow() === 0) sh.getRange(1, 1, 1, DAYS_COLUMNS.length).setValues([DAYS_COLUMNS]);
  var header = sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0];
  var missing = DAYS_COLUMNS.filter(function (c) { return header.indexOf(c) < 0; });
  if (missing.length) sh.getRange(1, header.length + 1, 1, missing.length).setValues([missing]);
  return header.concat(missing);
}

/** A Days-tab cell as 'yyyy-mm-dd', whether Sheets stored it as a date or as text. */
function dayKey_(v) {
  if (v instanceof Date) return Utilities.formatDate(v, 'Asia/Kolkata', 'yyyy-MM-dd');
  return String(v);
}

// ---------------------------------------------------------------- setup

function colLetter_(n) {
  var s = '';
  while (n > 0) { var m = (n - 1) % 26; s = String.fromCharCode(65 + m) + s; n = Math.floor((n - 1) / 26); }
  return s;
}

function col_(name) {
  var i = LOG_COLUMNS.indexOf(name);
  if (i < 0) throw new Error('No column ' + name);
  return colLetter_(i + 1);
}

function dailyFormula_() {
  var c = col_;
  var lastCol = colLetter_(LOG_COLUMNS.length);
  return '=QUERY(' + TABS.log + '!A1:' + lastCol + ', "select ' + c('day') + ', sum(' + c('kcal') + '), sum(' + c('protein_g') +
    '), sum(' + c('carbs_g') + '), sum(' + c('fat_g') + '), sum(' + c('fibre_g') + '), count(' + c('row_id') +
    ') where ' + c('status') + " = 'active' and " + c('food_id') + " <> 'UNMATCHED' and " + c('day') + ' is not null group by ' +
    c('day') + ' order by ' + c('day') + ' desc label ' + c('day') + " 'day', sum(" + c('kcal') + ") 'kcal', sum(" + c('protein_g') +
    ") 'protein_g', sum(" + c('carbs_g') + ") 'carbs_g', sum(" + c('fat_g') + ") 'fat_g', sum(" + c('fibre_g') + ") 'fibre_g', count(" +
    c('row_id') + ") 'items'\", 1)";
}

function calibrationFormula_() {
  var r = function (n) { return TABS.log + '!' + col_(n) + '2:' + col_(n); };
  return '=IFERROR(FILTER({' + [r('day'), r('item'), r('food_id'), r('weighed_g'), r('grams'), r('ai_grams'), r('ai_grams_nohint'), r('ai_unit_grams')].join(', ') +
    '}, ' + r('weighed_g') + '<>"", ' + r('status') + '="active"), "No weighed items yet")';
}

function setup_() {
  var ss = SpreadsheetApp.getActive();
  ss.setSpreadsheetTimeZone('Asia/Kolkata');
  var get = function (name) { return ss.getSheetByName(name) || ss.insertSheet(name); };

  var log = get(TABS.log);
  if (log.getLastRow() === 0) log.getRange(1, 1, 1, LOG_COLUMNS.length).setValues([LOG_COLUMNS]);
  log.setFrozenRows(1);

  var days = get(TABS.days);
  daysHeader_(days);
  days.setFrozenRows(1);
  days.getRange('B2:B').setDataValidation(SpreadsheetApp.newDataValidation().requireValueInList(DAY_TYPES, true).build());

  var targets = get(TABS.targets);
  if (targets.getLastRow() === 0) targets.getRange(1, 1, 3, 2).setValues([['target', 'per day'], ['kcal', 2300], ['protein_g', 175]]);

  var daily = get(TABS.daily);
  daily.getRange('A1').setFormula(dailyFormula_());
  daily.getRange('H1:J1').setValues([['day_type', 'kcal_vs_target', 'protein_vs_target']]);
  daily.getRange('H2').setFormula('=ARRAYFORMULA(IF(A2:A="",,IFERROR(VLOOKUP(A2:A, ' + TABS.days + '!A:B, 2, FALSE), "")))');
  daily.getRange('I2').setFormula('=ARRAYFORMULA(IF(A2:A="",,B2:B - ' + TABS.targets + '!B2))');
  daily.getRange('J2').setFormula('=ARRAYFORMULA(IF(A2:A="",,C2:C - ' + TABS.targets + '!B3))');

  var calib = get(TABS.calib);
  calib.getRange('A1:J1').setValues([['day', 'item', 'food_id', 'weighed_g', 'confirmed_g', 'ai_g_photo_hint', 'ai_g_photo_only', 'ai_g_count', 'confirmed_err', 'ai_err']]);
  calib.getRange('A2').setFormula(calibrationFormula_());
  calib.getRange('I2').setFormula('=ARRAYFORMULA(IF(ISNUMBER(D2:D), (E2:E - D2:D) / D2:D, ))');
  calib.getRange('J2').setFormula('=ARRAYFORMULA(IF(ISNUMBER(D2:D)*ISNUMBER(F2:F), (F2:F - D2:D) / D2:D, ))');
  calib.getRange('L1:M3').setValues([['median |error|', ''], ['after your fixes', ''], ['AI photo + hint', '']]);
  calib.getRange('M2').setFormula('=IFERROR(MEDIAN(ARRAYFORMULA(ABS(FILTER(I2:I, ISNUMBER(I2:I))))), "")');
  calib.getRange('M3').setFormula('=IFERROR(MEDIAN(ARRAYFORMULA(ABS(FILTER(J2:J, ISNUMBER(J2:J))))), "")');

  get(TABS.weekly);
  return { log: log, days: days };
}

/**
 * Run from the editor if anything reports a missing permission. Touches every Google service the script uses, so
 * Google asks for all of them at once: tick every box on the consent screen (Sheets, send email as you, triggers).
 */
function checkPermissions() {
  SpreadsheetApp.getActive().getName();
  MailApp.getRemainingDailyQuota();
  ScriptApp.getProjectTriggers();
  Logger.log('All permissions are in place: Sheets, Mail and triggers.');
}

/** Run once from the editor: tabs, a token for the app, and the Sunday trigger. */
function firstTimeSetup() {
  setup_();
  var props = PropertiesService.getScriptProperties();
  if (!props.getProperty('TOKEN')) props.setProperty('TOKEN', (Utilities.getUuid() + Utilities.getUuid()).replace(/-/g, '').slice(0, 40));
  installTriggers();
  Logger.log('Micro Foods token (paste into the app): ' + props.getProperty('TOKEN'));
}

function installTriggers() {
  ScriptApp.getProjectTriggers().forEach(function (t) { if (t.getHandlerFunction() === 'weeklyReport') ScriptApp.deleteTrigger(t); });
  ScriptApp.newTrigger('weeklyReport').timeBased().onWeekDay(ScriptApp.WeekDay.SUNDAY).atHour(21).create();
}

// ---------------------------------------------------------------- weekly report

function readTable_(sh) {
  var v = sh.getDataRange().getValues();
  var h = v.shift() || [];
  return v.map(function (r) { var o = {}; h.forEach(function (k, i) { o[k] = r[i]; }); return o; });
}

/**
 * The week's numbers. Pure: takes plain rows, so the repo's tests can check the arithmetic.
 * end = the Sunday (yyyy-mm-dd); the week is the 7 days ending on it.
 */
function weekSummary_(logRows, dayRows, end, kcalTarget, proteinTarget) {
  var endD = new Date(end + 'T00:00:00Z');
  var keys = [];
  for (var i = 6; i >= 0; i--) keys.push(new Date(endD.getTime() - i * 864e5).toISOString().slice(0, 10));
  var prevKeys = keys.map(function (k) { return new Date(new Date(k + 'T00:00:00Z').getTime() - 7 * 864e5).toISOString().slice(0, 10); });
  var rows = logRows.filter(function (r) { return r.status === 'active' && r.food_id !== 'UNMATCHED' && keys.indexOf(dayKey_(r.day)) >= 0; });
  var byDay = {};
  keys.forEach(function (k) { byDay[k] = { kcal: 0, protein: 0, items: 0 }; });
  rows.forEach(function (r) { var d = byDay[dayKey_(r.day)]; d.kcal += +r.kcal || 0; d.protein += +r.protein_g || 0; d.items++; });
  var logged = keys.filter(function (k) { return byDay[k].items > 0; });
  var avg = function (xs) { return xs.length ? xs.reduce(function (a, b) { return a + b; }, 0) / xs.length : null; };
  var dayType = {};
  var weight = {};
  dayRows.forEach(function (d) { var k = dayKey_(d.day); dayType[k] = d.day_type; if (d.weight_kg !== '' && d.weight_kg !== null) weight[k] = +d.weight_kg; });
  var bySlot = {};
  rows.forEach(function (r) { bySlot[r.slot] = (bySlot[r.slot] || 0) + (+r.protein_g || 0); });
  Object.keys(bySlot).forEach(function (s) { bySlot[s] = bySlot[s] / Math.max(1, logged.length); });
  var foods = {};
  rows.forEach(function (r) { foods[r.item] = (foods[r.item] || 0) + (+r.kcal || 0); });
  var top = Object.keys(foods).sort(function (a, b) { return foods[b] - foods[a]; }).slice(0, 5).map(function (k) { return [k, Math.round(foods[k])]; });
  var lastWeight = function (ks) { var w = null; ks.forEach(function (k) { if (weight[k] !== undefined) w = weight[k]; }); return w; };
  // body, water and watch columns of the Days tab: averages over the days that have them
  var weekDays = dayRows.filter(function (d) { return keys.indexOf(dayKey_(d.day)) >= 0; });
  var dayVals = function (c) { return weekDays.map(function (d) { return d[c]; }).filter(function (v) { return v !== undefined && v !== '' && v !== null; }).map(Number); };
  var dayAvg = function (c) { return avg(dayVals(c)); };
  var dayLast = function (c) { var v = dayVals(c); return v.length ? v[v.length - 1] : null; };
  var gym = logged.filter(function (k) { return dayType[k] === 'Gym'; });
  var rest = logged.filter(function (k) { return dayType[k] === 'Rest'; });
  return {
    start: keys[0], end: keys[6], daysLogged: logged.length,
    avgKcal: avg(logged.map(function (k) { return byDay[k].kcal; })),
    avgProtein: avg(logged.map(function (k) { return byDay[k].protein; })),
    kcalDaysOnTarget: logged.filter(function (k) { return Math.abs(byDay[k].kcal - kcalTarget) <= 0.1 * kcalTarget; }).length,
    proteinDaysOnTarget: logged.filter(function (k) { return byDay[k].protein >= proteinTarget; }).length,
    gymAvgKcal: avg(gym.map(function (k) { return byDay[k].kcal; })),
    restAvgKcal: avg(rest.map(function (k) { return byDay[k].kcal; })),
    proteinBySlot: bySlot,
    topFoods: top,
    unmatched: logRows.filter(function (r) { return r.status === 'active' && r.food_id === 'UNMATCHED' && keys.indexOf(dayKey_(r.day)) >= 0; }).length,
    lowConfidence: rows.filter(function (r) { return +r.confidence < 0.5; }).length,
    water: dayAvg('water_ml'), steps: dayAvg('steps'), sleep: dayAvg('sleep_h'), bodyFat: dayLast('body_fat_pct'),
    weightNow: lastWeight(keys), weightBefore: lastWeight(prevKeys),
    byDay: keys.map(function (k) { return [k, Math.round(byDay[k].kcal), Math.round(byDay[k].protein), dayType[k] || '']; })
  };
}

function weeklyReport() {
  var ss = SpreadsheetApp.getActive();
  setup_();
  var end = Utilities.formatDate(new Date(), 'Asia/Kolkata', 'yyyy-MM-dd');
  var t = readTable_(ss.getSheetByName(TABS.targets));
  var target = function (name, d) { var r = t.filter(function (x) { return x.target === name; })[0]; return r ? +r['per day'] : d; };
  var s = weekSummary_(readTable_(ss.getSheetByName(TABS.log)), readTable_(ss.getSheetByName(TABS.days)), end, target('kcal', 2300), target('protein_g', 175));
  var r0 = function (x) { return x === null ? '-' : Math.round(x); };
  var lines = [
    'Micro Foods week ' + s.start + ' to ' + s.end + ' (' + s.daysLogged + ' of 7 days logged)',
    'Average: ' + r0(s.avgKcal) + ' kcal, ' + r0(s.avgProtein) + ' g protein a day',
    'Days within 10% of kcal target: ' + s.kcalDaysOnTarget + '; days at or above protein target: ' + s.proteinDaysOnTarget,
    'Gym days avg ' + r0(s.gymAvgKcal) + ' kcal; rest days avg ' + r0(s.restAvgKcal) + ' kcal',
    'Protein per logged day by slot: ' + Object.keys(s.proteinBySlot).map(function (k) { return k + ' ' + Math.round(s.proteinBySlot[k]) + ' g'; }).join(', '),
    'Top foods by kcal: ' + s.topFoods.map(function (x) { return x[0] + ' ' + x[1]; }).join(', '),
    'Unmatched items: ' + s.unmatched + '; low-confidence items: ' + s.lowConfidence,
    'Weight: ' + (s.weightNow === null ? 'no reading this week' : s.weightNow + ' kg') + (s.weightNow !== null && s.weightBefore !== null ? ' (' + (s.weightNow - s.weightBefore >= 0 ? '+' : '') + (Math.round((s.weightNow - s.weightBefore) * 10) / 10) + ' kg on last week)' : '')
  ];
  var extra = [];
  if (s.water !== null) extra.push('water ' + Math.round(s.water / 100) / 10 + ' L');
  if (s.steps !== null) extra.push(Math.round(s.steps) + ' steps');
  if (s.sleep !== null) extra.push(Math.round(s.sleep * 10) / 10 + ' h sleep');
  if (s.bodyFat !== null) extra.push('body fat ' + s.bodyFat + '%');
  if (extra.length) lines.push('A day on average: ' + extra.join(', '));
  var sh = ss.getSheetByName(TABS.weekly);
  var block = lines.map(function (l) { return [l, '', '', '']; }).concat([['day', 'kcal', 'protein_g', 'day_type']]).concat(s.byDay).concat([['', '', '', '']]);
  sh.insertRowsBefore(1, block.length);
  sh.getRange(1, 1, block.length, 4).setValues(block);
  try {
    MailApp.sendEmail(Session.getEffectiveUser().getEmail(), 'Micro Foods: week to ' + s.end, lines.join('\n') + '\n\nSheet: ' + ss.getUrl());
  } catch (err) {
    Logger.log('Weekly report written to the tab, but not emailed: ' + err);  // e.g. the Gmail permission was not ticked
  }
  return s;
}
