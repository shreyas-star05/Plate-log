"""Live check of a deployed Micro Foods Sheet script, run from GitHub Actions.

Usage: python3 tools/live_check.py <web app url> <token>
Calls the real script the way the app does (POST, then follow Google's redirect with GET) and prints
what each step returned and how long it took. It writes ONE clearly marked test row (status "test",
0 kcal) so the Sheet write path is checked too; formulas only count rows whose status is "active".
"""
import base64, json, sys, time, urllib.request, uuid

URL, TOKEN = sys.argv[1], sys.argv[2]
FOODS = json.load(open('data/foods.json'))['foods']


def model_list():
    out = []
    for f in FOODS:
        units = []
        if 'piece' in f['units']: units.append('piece')
        if f.get('katori_g_per_ml') is not None: units.append('katori')
        for u in ['bowl', 'plate', 'glass', 'cup', 'scoop', 'tbsp', 'tsp']:
            if u in f['units'] and u not in units: units.append(u)
        units.append('g')
        out.append({'id': f['id'], 'name': f['name'], 'aliases': f['aliases'][:4], 'units': units})
    return out


def post(body, label):
    body = dict(body, token=TOKEN)
    data = json.dumps(body).encode()
    req = urllib.request.Request(URL, data=data, headers={'Content-Type': 'application/json'})
    t = time.time()
    try:
        with urllib.request.urlopen(req, timeout=180) as r:
            text = r.read().decode()
            code = r.status
    except urllib.error.HTTPError as e:
        text, code = e.read().decode(errors='replace'), e.code
    except Exception as e:  # network
        text, code = repr(e), -1
    ms = int((time.time() - t) * 1000)
    try:
        js = json.loads(text)
    except Exception:
        js = None
    print(f'\n=== {label}: HTTP {code} in {ms} ms')
    if js is None:
        print('NOT JSON. First 400 chars:\n' + text[:400])
    else:
        s = json.dumps(js, ensure_ascii=False)
        print(s[:1500] + (' ...' if len(s) > 1500 else ''))
    return js, ms


# 1. GET
t = time.time()
try:
    with urllib.request.urlopen(URL, timeout=60) as r:
        print(f'=== GET: HTTP {r.status} in {int((time.time()-t)*1000)} ms\n' + r.read().decode()[:300])
except Exception as e:
    print('=== GET failed:', repr(e))

# 2. ping
post({'action': 'ping'}, 'ping')

# 3. analyze a typed description (no photo)
foods = model_list()
post({'action': 'analyze', 'foods': foods, 'hint': '3 chapati, 1 katori varan, bhendi bhaji, ghee roti', 'with_hint': True, 'save_photo': False}, 'analyze typed description')

# 4. analyze real food photos (Wikimedia Commons), without saving them to Drive
for name in sys.argv[3:]:
    try:
        img = open(name, 'rb').read()
    except Exception as e:
        print('no image', name, e); continue
    post({'action': 'analyze', 'foods': foods, 'hint': '', 'with_hint': True, 'save_photo': False,
          'image_b64': base64.b64encode(img).decode(), 'mime': 'image/jpeg'}, f'analyze photo {name} ({len(img)//1024} KB)')

# 5. one test row, so the write path and permissions are checked
rid = 'test-' + uuid.uuid4().hex[:12]
row = {'row_id': rid, 'meal_id': rid, 'item_id': rid, 'logged_at': time.strftime('%Y-%m-%d %H:%M'), 'day': time.strftime('%Y-%m-%d'),
       'slot': 'Test', 'item': 'CONNECTION TEST (ignore)', 'food_id': 'UNMATCHED', 'qty': 0, 'unit': 'g', 'grams': 0, 'kcal': 0,
       'protein_g': 0, 'status': 'test', 'model': 'live-check', 'app_version': 'live-check'}
post({'action': 'append', 'rows': [row]}, 'append one test row')
post({'action': 'append', 'rows': [row]}, 'append the same row again (must be skipped)')
