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


# ------------------------------------------------------------------ timing of each hop, to see where slow answers come from
import http.client, urllib.parse


def hop(method, url, body=None, timeout=45):
    u = urllib.parse.urlsplit(url)
    c = http.client.HTTPSConnection(u.netloc, timeout=timeout)
    t = time.time()
    try:
        c.request(method, u.path + ('?' + u.query if u.query else ''), body=body, headers={'Content-Type': 'application/json'} if body else {})
        r = c.getresponse()
        data = r.read()
        return r.status, r.getheader('Location'), int((time.time() - t) * 1000), data[:120]
    except Exception as e:
        return -1, None, int((time.time() - t) * 1000), repr(e)[:120].encode()
    finally:
        c.close()


print('\n=== 6 pings, each hop timed separately (POST to script.google.com, then GET of the result)')
for i in range(6):
    s1, loc, ms1, _ = hop('POST', URL, json.dumps({'action': 'ping', 'token': TOKEN}).encode())
    if s1 in (301, 302, 303, 307) and loc:
        s2, _, ms2, data = hop('GET', loc)
        print(f'ping {i + 1}: POST {s1} in {ms1} ms -> GET {s2} in {ms2} ms {data[:60]!r}')
    else:
        print(f'ping {i + 1}: POST {s1} in {ms1} ms (no redirect)')
    time.sleep(2)
