"""Live check of a deployed Micro Foods Sheet script, run from GitHub Actions.

Usage: python3 tools/live_check.py <web app url> <token>
Calls the real script the way the app does (POST, then follow Google's redirect with GET) and prints what each
step returned and how long it took. It writes at most ONE clearly marked test row (fixed id, so re-runs add
nothing; status "test", 0 kcal): formulas and reports only count rows whose status is "active".
"""
import json, sys, time, urllib.request

URL, TOKEN = sys.argv[1], sys.argv[2]


def post(body, label):
    body = dict(body, token=TOKEN)
    req = urllib.request.Request(URL, data=json.dumps(body).encode(), headers={'Content-Type': 'application/json'})
    t = time.time()
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            text, code = r.read().decode(), r.status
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
    print('NOT JSON. First 400 chars:\n' + text[:400] if js is None else json.dumps(js, ensure_ascii=False)[:1500])
    return js


t = time.time()
try:
    with urllib.request.urlopen(URL, timeout=60) as r:
        print(f'=== GET: HTTP {r.status} in {int((time.time()-t)*1000)} ms\n' + r.read().decode()[:300])
except Exception as e:
    print('=== GET failed:', repr(e))

ping = post({'action': 'ping'}, 'ping') or {}
version = ping.get('version', 1)
print(f'\nScript version deployed: {version}')

rid = 'test-connection-check'
row = {'row_id': rid, 'meal_id': rid, 'item_id': rid, 'logged_at': time.strftime('%Y-%m-%d %H:%M'), 'day': time.strftime('%Y-%m-%d'),
       'slot': 'Test', 'item': 'CONNECTION TEST (ignore)', 'food_id': 'UNMATCHED', 'qty': 0, 'unit': 'g', 'grams': 0, 'kcal': 0,
       'protein_g': 0, 'status': 'test', 'model': 'live-check', 'app_version': 'live-check'}
post({'action': 'append', 'rows': [row]}, 'append the test row (skipped if a previous check already added it)')
st = post({'action': 'set_status', 'statuses': {rid: 'deleted'}}, 'set_status on the test row (needs script version 2)') or {}
if st.get('ok'):
    print('\nEdits and deletes from the app WILL reach this Sheet.')
else:
    print('\nThis script cannot take edits or deletes yet (version 1): meals still arrive; update the script for edits.')
