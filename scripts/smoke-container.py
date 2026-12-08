#!/usr/bin/env python3
"""Build-independent Docker smoke check; uses no real credentials or databases."""
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request

image = sys.argv[1] if len(sys.argv) > 1 else 'scout-backend:render-dev'
container = subprocess.check_output([
    'docker', 'run', '--detach', '--publish', '127.0.0.1::10000',
    '--env', 'PORT=10000', '--env', 'SUPABASE_URL=https://test-project.supabase.co', image
], text=True).strip()
try:
    info = json.loads(subprocess.check_output(['docker', 'inspect', container]))[0]
    assert info['Config']['User'] == '10001:10001', 'Container must run without root privileges'
    port = info['NetworkSettings']['Ports']['10000/tcp'][0]['HostPort']
    base = 'http://127.0.0.1:' + port
    def request(path, headers=None):
        try:
            with urllib.request.urlopen(urllib.request.Request(base + path, headers=headers or {}), timeout=3) as response:
                return response.status, response.read()
        except urllib.error.HTTPError as error:
            return error.code, error.read()
    for attempt in range(120):
        try:
            status, body = request('/actuator/health/readiness')
            if status == 200:
                assert json.loads(body) == {'status': 'UP'}
                break
        except (OSError, urllib.error.URLError):
            pass
        time.sleep(0.5)
    else:
        raise AssertionError('Container did not become ready within 60 seconds')
    assert request('/actuator/health/liveness')[0] == 200
    status, body = request('/v1/screens/auth/login', {'X-Scout-Capabilities': 'auth-composition-v2'})
    assert status == 200 and b'presentation' in body
    assert request('/v1/screens/auth/login')[0] == 426
    assert request('/v1/session')[0] == 401
    assert request('/v1/session', {'Authorization': 'Bearer malformed'})[0] == 401
    assert request('/v1/me')[0] == 401
    print('PASS: non-root image, PORT binding, readiness/liveness, styled contract, capability and bearer rejection')
finally:
    subprocess.run(['docker', 'rm', '--force', container], check=True, stdout=subprocess.DEVNULL)
