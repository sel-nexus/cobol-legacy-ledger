"""Executable production-proxy CORS regression; use only disposable seeded data."""
import json
import os
import urllib.error
import urllib.request

base = os.environ.get("PROXY_TEST_URL", "http://127.0.0.1:3000")
for host in ["release-one.example", "release-two.example"]:
    for origin, expected in [("https://" + host, 200), ("https://untrusted.example", 403)]:
        for method in ["POST", "OPTIONS"]:
            headers = {"Host": host, "X-Forwarded-Proto": "https", "Origin": origin}
            data = None
            if method == "POST":
                headers["Content-Type"] = "application/json"
                data = json.dumps({"email": "maya@example.com", "password": "Riverbank-demo-2026"}).encode()
            else:
                headers["Access-Control-Request-Method"] = "POST"
                headers["Access-Control-Request-Headers"] = "content-type"
            request = urllib.request.Request(base + "/api/v1/auth/login", headers=headers, data=data, method=method)
            try:
                response = urllib.request.urlopen(request, timeout=15)
            except urllib.error.HTTPError as error:
                response = error
            assert response.status == expected, (host, method, response.status, expected)
print("Proxy HTTPS same-origin login/preflight and unrelated-origin rejection passed for two release hosts")
