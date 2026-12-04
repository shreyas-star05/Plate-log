// In-memory fakes of the Apps Script services, shared by the tests (run.js) and the local test server (server.js).
'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const ROOT = path.join(__dirname, '..', '..');
const CODE = fs.readFileSync(path.join(ROOT, 'apps-script', 'Code.gs'), 'utf8');

// ---------- fakes ----------
function colNum(letters) { let n = 0; for (const ch of letters) n = n * 26 + (ch.charCodeAt(0) - 64); return n; }

class FakeSheet {
  constructor(name) { this.name = name; this.cells = []; this.formulas = {}; this.validations = {}; this.frozen = 0; }
  getName() { return this.name; }
  getLastRow() { for (let r = this.cells.length; r > 0; r--) if ((this.cells[r - 1] || []).some(v => v !== '' && v !== undefined)) return r; return 0; }
  getLastColumn() { return Math.max(0, ...this.cells.map(r => r.length)); }
  setFrozenRows(n) { this.frozen = n; }
  get(r, c) { return ((this.cells[r - 1] || [])[c - 1]) ?? ''; }
  put(r, c, v) { while (this.cells.length < r) this.cells.push([]); const row = this.cells[r - 1]; while (row.length < c) row.push(''); row[c - 1] = v; }
  getRange(a, b, c, d) {
    if (typeof a === 'string') {
      const m = a.match(/^([A-Z]+)(\d+)?(?::([A-Z]+)(\d+)?)?$/);
      const r1 = +(m[2] || 1), c1 = colNum(m[1]);
      const c2 = m[3] ? colNum(m[3]) : c1, r2 = m[3] ? (m[4] ? +m[4] : 1000) : r1;
      return new FakeRange(this, r1, c1, r2 - r1 + 1, c2 - c1 + 1);
    }
    return new FakeRange(this, a, b, c || 1, d || 1);
  }
  getDataRange() { return new FakeRange(this, 1, 1, this.getLastRow(), this.getLastColumn()); }
  insertRowsBefore(r, n) { this.cells.splice(r - 1, 0, ...Array.from({ length: n }, () => [])); }
  rows() { return this.cells.slice(0, this.getLastRow()); }
}
class FakeRange {
  constructor(sh, r, c, nr, nc) { Object.assign(this, { sh, r, c, nr, nc }); }
  getValues() { const out = []; for (let i = 0; i < this.nr; i++) { const row = []; for (let j = 0; j < this.nc; j++) row.push(this.sh.get(this.r + i, this.c + j)); out.push(row); } return out; }
  setValues(v) {
    assert.equal(v.length, this.nr, 'setValues row count'); v.forEach(row => assert.equal(row.length, this.nc, 'setValues col count'));
    v.forEach((row, i) => row.forEach((x, j) => this.sh.put(this.r + i, this.c + j, x))); return this;
  }
  setValue(v) { this.sh.put(this.r, this.c, v); return this; }
  setFormula(f) { this.sh.formulas[`${this.r},${this.c}`] = f; this.sh.put(this.r, this.c, '(formula)'); return this; }
  setDataValidation(v) { this.sh.validations[`${this.r},${this.c}`] = v; return this; }
}

function makeEnv(props = {}) {
  const sheets = {};
  const calls = { fetch: [], mail: [], files: [], triggers: [], logs: [] };
  const responses = [];
  const store = Object.assign({}, props);
  const ss = {
    getSheetByName: n => sheets[n] || null,
    insertSheet: n => (sheets[n] = new FakeSheet(n)),
    setSpreadsheetTimeZone: () => {},
    getName: () => 'Micro Foods', getUrl: () => 'https://docs.google.com/spreadsheets/d/x'
  };
  const dv = { requireValueInList(list) { this.list = list; return this; }, build() { return { list: this.list }; } };
  const ctx = {
    SpreadsheetApp: { getActive: () => ss, newDataValidation: () => Object.create(dv) },
    PropertiesService: { getScriptProperties: () => ({ getProperty: k => (k in store ? store[k] : null), setProperty: (k, v) => { store[k] = v; } }) },
    UrlFetchApp: {
      fetch: (url, opts) => {
        calls.fetch.push({ url, opts, body: JSON.parse(opts.payload) });
        const r = responses.shift() || { code: 500, body: 'no fake response left' };
        return { getResponseCode: () => r.code, getContentText: () => (typeof r.body === 'string' ? r.body : JSON.stringify(r.body)) };
      }
    },
    LockService: { getScriptLock: () => ({ waitLock: () => {}, releaseLock: () => {} }) },
    DriveApp: {
      createFolder: () => ({ getId: () => 'folder1', createFile: b => { calls.files.push(b); return { getUrl: () => 'https://drive.google.com/file/' + b.name }; } }),
      getFolderById: () => ({ createFile: b => { calls.files.push(b); return { getUrl: () => 'https://drive.google.com/file/' + b.name }; } })
    },
    Utilities: {
      newBlob: (bytes, mime, name) => ({ bytes, mime, name }),
      base64Decode: s => Buffer.from(s, 'base64'),
      getUuid: () => require('node:crypto').randomUUID(),
      formatDate: (d, tz, fmt) => new Date(d.getTime() + 330 * 60000).toISOString().slice(0, 10)
    },
    ContentService: { createTextOutput: s => ({ s, setMimeType() { return this; } }), MimeType: { JSON: 'json' } },
    MailApp: { sendEmail: (to, subj, body) => calls.mail.push({ to, subj, body }) },
    Session: { getEffectiveUser: () => ({ getEmail: () => 'me@example.com' }) },
    ScriptApp: {
      getProjectTriggers: () => calls.triggers, deleteTrigger: t => calls.triggers.splice(calls.triggers.indexOf(t), 1),
      newTrigger: fn => ({ timeBased: () => ({ onWeekDay: day => ({ atHour: h => ({ create: () => calls.triggers.push({ fn, day, h, getHandlerFunction: () => fn }) }) }) }) }),
      WeekDay: { SUNDAY: 'SUNDAY' }
    },
    Logger: { log: s => calls.logs.push(s) },
    JSON, Math, Date, String, Object, Array, Error, Number, Buffer
  };
  vm.createContext(ctx);
  vm.runInContext(CODE, ctx);
  const post = body => JSON.parse(ctx.doPost({ postData: { contents: JSON.stringify(body) } }).s);
  return { ctx, sheets, calls, responses, store, post };
}


module.exports = { makeEnv, FakeSheet, FakeRange, ROOT, CODE };
