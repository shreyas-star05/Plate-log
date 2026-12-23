// A local stand-in for the two services the app talks to, for the emulator test (the emulator reaches this
// computer at 10.0.2.2):
//  - /exec            the REAL apps-script/Code.gs running on in-memory Sheets, answering like Apps Script does
//                     (POST -> 302 redirect -> GET the result), so the app's redirect handling is exercised too;
//  - /v1beta/models/  a fake Gemini that answers in Gemini's REST format, checks the key header and the request
//                     shape, and refuses the first meal request on gemini-3.8-flash with 429 (quota) so the app's
//                     fallback to the next model is tested.
//  - /api/v2/product/ a fake Open Food Facts for barcode scans.
// Debug: GET /debug/sheet (Log and Days tabs as JSON), GET /debug/gemini (requests received).
// Run: node apps-script/test/server.js [port]
'use strict';
const http = require('node:http');
const crypto = require('node:crypto');
const { makeEnv } = require('./fakes.js');

const PORT = +(process.argv[2] || 8080);
const TOKEN = 'test-token-0123456789abcdef';
const GEMINI_KEY = 'test-gemini-key';
let env = makeEnv({ TOKEN });
env.ctx.setup_();
const results = new Map();
const geminiLog = [];
let refusedOnce = false;

function send(res, code, obj, headers = {}) {
  const body = typeof obj === 'string' ? obj : JSON.stringify(obj);
  res.writeHead(code, Object.assign({ 'Content-Type': 'application/json; charset=utf-8' }, headers));
  res.end(body);
}

function readBody(req) {
  return new Promise(resolve => { let b = ''; req.on('data', c => (b += c)); req.on('end', () => resolve(b)); });
}

function geminiError(code, status, message) { return { error: { code, message, status } }; }

function answer(model, obj) {
  return {
    candidates: [{ content: { role: 'model', parts: [{ text: 'Looking at the plate.', thought: true }, { text: JSON.stringify(obj) }] }, finishReason: 'STOP' }],
    modelVersion: model
  };
}

function mealItems(prompt) {
  const m = prompt.match(/HINT from the person[^:]*: (.*)/);
  const hint = (m ? m[1] : '').toLowerCase();
  const photoOnly = !m;
  const est = (k, p, c, f, fi = 2) => ({ kcal_100g: k, protein_100g: p, carbs_100g: c, fat_100g: f, fibre_100g: fi });
  const items = [
    Object.assign({ food_id: 'chapati', name: 'Chapati', qty: 3, unit: 'piece', grams: photoOnly ? 90 : 105, confidence: 0.9 }, est(300, 9, 45, 9)),
    Object.assign({ food_id: 'bhindi', name: 'Bhendi bhaji', qty: 1, unit: 'katori', grams: photoOnly ? 150 : 130, confidence: 0.7 }, est(110, 2, 8, 8)),
    Object.assign({ food_id: 'dal', name: 'Varan', qty: 1, unit: 'katori', grams: photoOnly ? 140 : 160, confidence: 0.8 }, est(60, 4, 8, 1))
  ];
  if (hint.includes('ghee')) items.push(Object.assign({ food_id: 'ghee', name: 'Ghee on chapati', qty: 3, unit: 'tsp', grams: 13, confidence: 0.6, addon_for: 'Chapati' }, est(900, 0, 0, 100, 0)));
  if (hint.includes('kharvas')) items.push(Object.assign({ food_id: 'NONE', name: 'Kharvas', qty: 1, unit: 'piece', grams: 90, confidence: 0.6 }, est(250, 8, 35, 9, 5)));
  return { items, note: photoOnly ? 'photo only' : 'home lunch' };
}

function gemini(model, req, body, res) {
  if (req.headers['x-goog-api-key'] !== GEMINI_KEY) return send(res, 400, geminiError(400, 'INVALID_ARGUMENT', 'API key not valid. Please pass a valid API key.'));
  let b;
  try { b = JSON.parse(body); } catch (e) { return send(res, 400, geminiError(400, 'INVALID_ARGUMENT', 'Invalid JSON payload received.')); }
  const parts = (((b.contents || [])[0] || {}).parts) || [];
  const prompt = (parts[0] || {}).text || '';
  const gen = b.generationConfig || {};
  if (gen.responseMimeType !== 'application/json') return send(res, 400, geminiError(400, 'INVALID_ARGUMENT', 'expected JSON mode'));
  const tc = gen.thinkingConfig;
  if (tc && model.startsWith('gemini-3') && !tc.thinkingLevel) return send(res, 400, geminiError(400, 'INVALID_ARGUMENT', 'Gemini 3 models take thinking_level'));
  if (tc && model.startsWith('gemini-2.5') && typeof tc.thinkingBudget !== 'number') return send(res, 400, geminiError(400, 'INVALID_ARGUMENT', 'thinking budget expected'));
  const kind = /body composition scale/.test(prompt) ? 'scale' : /home recipe/.test(prompt) ? 'recipe' : /nutrition label/.test(prompt) ? 'label' : /FOOD LIST/.test(prompt) ? 'meal' : 'ping';
  const image = parts.find(p => p.inlineData);
  geminiLog.push({ model, kind, image: !!image, imageBytes: image ? Buffer.from(image.inlineData.data, 'base64').length : 0, hint: (prompt.match(/HINT from the person[^:]*: (.*)/) || [])[1] || null, schema: !!gen.responseSchema });
  if (!['gemini-3.8-flash', 'gemini-3.5-flash', 'gemini-2.5-flash'].includes(model)) return send(res, 404, geminiError(404, 'NOT_FOUND', `models/${model} is not found for API version v1beta`));
  if (kind === 'meal' && model === 'gemini-3.8-flash' && !refusedOnce) {
    refusedOnce = true;
    return send(res, 429, geminiError(429, 'RESOURCE_EXHAUSTED', 'You exceeded your current quota, please check your plan and billing details.'));
  }
  if (kind === 'scale') return send(res, 200, answer(model, { weight_kg: 82.35, body_fat_pct: 23.6, muscle_kg: 59.8, body_water_pct: 52.4, visceral_fat: 10.5, bmr_kcal: 1738, body_age: 31 }));
  if (kind === 'recipe') return send(res, 200, answer(model, { name: 'Dudhi kofta', serving_g: 180, kcal_100g: 120, protein_100g: 4, carbs_100g: 10, fat_100g: 7, fibre_100g: 2 }));
  if (kind === 'label') return send(res, 200, answer(model, { name: 'MuscleBlaze Raw Whey', serving_g: 33, kcal_100g: 378, protein_100g: 75.8, carbs_100g: 6, fat_100g: 6, fibre_100g: 0 }));
  if (kind === 'meal') {
    if (!prompt.includes('chapati|Chapati')) return send(res, 400, geminiError(400, 'INVALID_ARGUMENT', 'food list missing'));
    return send(res, 200, answer(model, mealItems(prompt)));
  }
  return send(res, 200, answer(model, { ok: true }));
}

const server = http.createServer(async (req, res) => {
  const body = await readBody(req);
  const url = new URL(req.url, `http://${req.headers.host}`);
  try {
    const gm = url.pathname.match(/^\/v1beta\/models\/([^:]+):generateContent$/);
    if (gm && req.method === 'POST') return gemini(gm[1], req, body, res);
    if (url.pathname === '/exec' && req.method === 'POST') {
      // Apps Script answers a POST with a redirect; the result is fetched with GET
      const out = env.post(JSON.parse(body || '{}'));
      const id = crypto.randomUUID();
      results.set(id, out);
      res.writeHead(302, { Location: `http://${req.headers.host}/echo/${id}` });
      return res.end();
    }
    if (url.pathname === '/exec' && req.method === 'GET') return send(res, 200, env.ctx.doGet().s);
    // a stand-in for Open Food Facts: one known product, everything else unknown
    const off = url.pathname.match(/^\/api\/v2\/product\/(\d+)\.json$/);
    if (off) {
      if (!/^MicroFoods\//.test(req.headers['user-agent'] || '')) return send(res, 403, { error: 'say who you are' });
      if (off[1] !== '8901234567894') return send(res, 404, { status: 0, status_verbose: 'product not found' });
      return send(res, 200, { status: 1, product: { product_name: 'Masala Oats', brands: 'Testbrand', serving_quantity: 40, nutriments: { 'energy-kcal_100g': 390, proteins_100g: 11, carbohydrates_100g: 62, fat_100g: 9, fiber_100g: 9 } } });
    }
    const em = url.pathname.match(/^\/echo\/(.+)$/);
    if (em && results.has(em[1])) return send(res, 200, results.get(em[1]));
    if (url.pathname === '/debug/sheet') {
      const tab = name => { const s = env.sheets[name]; if (!s) return []; const rows = s.rows(); const h = rows[0] || []; return rows.slice(1).map(r => Object.fromEntries(h.map((k, i) => [k, r[i]]))); };
      return send(res, 200, { log: tab('Log'), days: tab('Days') });
    }
    if (url.pathname === '/debug/gemini') return send(res, 200, geminiLog);
    if (url.pathname === '/debug/reset' && req.method === 'POST') { env = makeEnv({ TOKEN }); env.ctx.setup_(); results.clear(); geminiLog.length = 0; refusedOnce = false; return send(res, 200, { ok: true }); }
    send(res, 404, { error: 'not found: ' + url.pathname });
  } catch (e) {
    send(res, 500, { error: String(e && e.stack || e) });
  }
});

server.listen(PORT, '0.0.0.0', () => console.log(`test server on :${PORT} (token ${TOKEN}, gemini key ${GEMINI_KEY})`));
