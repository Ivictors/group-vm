"""Exercise the local catalog API with access tokens issued by local Keycloak."""

import base64
import json
import os
from pathlib import Path
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from uuid import uuid4


LOCAL_ENV = Path(__file__).with_name(".env")
REALM = "catalog-local"


def local_config():
    values = {}
    for line in LOCAL_ENV.read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            key, value = line.split("=", 1)
            values[key] = value
    return values


def call(method, url, *, body=None, bearer=None, form=False):
    headers = {}
    data = None
    if body is not None:
        if form:
            data = urllib.parse.urlencode(body).encode()
            headers["Content-Type"] = "application/x-www-form-urlencoded"
        else:
            data = json.dumps(body).encode()
            headers["Content-Type"] = "application/json"
    if bearer:
        headers["Authorization"] = f"Bearer {bearer}"
    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        response = urllib.request.urlopen(request, timeout=20)
    except urllib.error.HTTPError as error:
        response = error
    raw = response.read()
    result = json.loads(raw) if raw and response.headers.get_content_type().endswith("json") else None
    return response.status, result


def expect_status(label, actual, expected):
    if actual != expected:
        raise AssertionError(f"{label}: expected HTTP {expected}, received {actual}")
    print(f"PASS {label}: HTTP {expected}")


def wait_http(label, url, timeout=240):
    deadline = time.monotonic() + timeout
    while True:
        try:
            status, result = call("GET", url)
        except OSError:
            status, result = None, None
        if status == 200:
            print(f"PASS {label}: HTTP 200")
            return result
        if time.monotonic() >= deadline:
            raise AssertionError(f"{label} not ready within {timeout} seconds")
        time.sleep(2)


def payload(token):
    encoded = token.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(encoded + "=" * (-len(encoded) % 4)))


def admin_get(base, path, token):
    status, result = call("GET", f"{base}/admin/realms/{REALM}{path}", bearer=token)
    expect_status("Keycloak admin lookup", status, 200)
    return result


def client_id(base, name, token):
    clients = admin_get(base, f"/clients?clientId={name}", token)
    if len(clients) != 1 or clients[0]["clientId"] != name:
        raise AssertionError(f"Keycloak client {name} is missing")
    return clients[0]["id"]


def service_token(base, name, admin_token):
    identifier = client_id(base, name, admin_token)
    credential = admin_get(base, f"/clients/{identifier}/client-secret", admin_token)["value"]
    status, result = call(
        "POST",
        f"{base}/realms/{REALM}/protocol/openid-connect/token",
        body={"grant_type": "client_credentials", "client_id": name, "client_secret": credential},
        form=True,
    )
    expect_status(f"Keycloak token {name}", status, 200)
    return result["access_token"], identifier


def assign_admin_role(base, admin_token, smoke_client_id, catalog_client_id):
    service_user = admin_get(base, f"/clients/{smoke_client_id}/service-account-user", admin_token)
    role = admin_get(base, f"/clients/{catalog_client_id}/roles/catalog_admin", admin_token)
    path = f"/users/{service_user['id']}/role-mappings/clients/{catalog_client_id}"
    existing = admin_get(base, path, admin_token)
    if not any(item["id"] == role["id"] for item in existing):
        status, _ = call("POST", f"{base}/admin/realms/{REALM}{path}", body=[role], bearer=admin_token)
        expect_status("Keycloak role assignment", status, 204)


def run():
    config = local_config()
    catalog = f"http://127.0.0.1:{config.get('CATALOG_API_PORT', '18081')}"
    keycloak = f"http://127.0.0.1:{config.get('CATALOG_KEYCLOAK_PORT', '18080')}"
    wait_http("catalog readiness", f"{catalog}/actuator/health/readiness")
    discovery = wait_http("Keycloak discovery", f"{keycloak}/realms/{REALM}/.well-known/openid-configuration")
    if discovery["issuer"] != f"{keycloak}/realms/{REALM}":
        raise AssertionError("Keycloak issuer differs from the catalog configuration")

    status, master = call(
        "POST",
        f"{keycloak}/realms/master/protocol/openid-connect/token",
        body={
            "grant_type": "password",
            "client_id": "admin-cli",
            "username": "catalog-local-admin",
            "password": config["KC_BOOTSTRAP_ADMIN_PASSWORD"],
        },
        form=True,
    )
    expect_status("Keycloak local bootstrap login", status, 200)
    admin_token = master["access_token"]
    catalog_client_id = client_id(keycloak, "catalog-service", admin_token)
    admin_client_id = client_id(keycloak, "catalog-smoke-admin", admin_token)
    assign_admin_role(keycloak, admin_token, admin_client_id, catalog_client_id)
    authorized, _ = service_token(keycloak, "catalog-smoke-admin", admin_token)
    forbidden, _ = service_token(keycloak, "catalog-smoke-no-role", admin_token)
    admin_claims = payload(authorized)
    no_role_claims = payload(forbidden)
    if "catalog-service" not in admin_claims.get("aud", []):
        raise AssertionError("Admin token lacks catalog-service audience")
    if "catalog_admin" not in admin_claims.get("resource_access", {}).get("catalog-service", {}).get("roles", []):
        raise AssertionError("Admin token lacks catalog_admin client role")
    if "catalog-service" not in no_role_claims.get("aud", []):
        raise AssertionError("No-role token lacks catalog-service audience")

    public = f"{catalog}/api/v1/products"
    admin = f"{catalog}/api/v1/admin/products"
    expect_status("anonymous public list", call("GET", public)[0], 200)
    expect_status("anonymous admin denial", call("GET", admin)[0], 401)
    expect_status("invalid token denial", call("GET", admin, bearer="invalid")[0], 401)
    expect_status("valid token without role denial", call("GET", admin, bearer=forbidden)[0], 403)
    invalid_identity_url = os.environ.get("CATALOG_INVALID_IDENTITY_URL")
    if invalid_identity_url:
        expect_status("misconfigured identity denies valid admin token",
                      call("GET", f"{invalid_identity_url}/api/v1/admin/products", bearer=authorized)[0], 401)
        expect_status("misconfigured identity keeps public reads available",
                      call("GET", f"{invalid_identity_url}/api/v1/products")[0], 200)

    product = {
        "sku": f"SMOKE-{uuid4().hex[:12]}",
        "name": "Local smoke product",
        "price": {"currency": "BRL", "amount": "129.90"},
        "weightGrams": 1000,
        "lengthCm": 20,
        "widthCm": 20,
        "heightCm": 20,
    }
    status, created = call("POST", admin, body=product, bearer=authorized)
    expect_status("authenticated draft creation", status, 201)
    identifier = created["id"]
    if created["status"] != "DRAFT" or created["priceHistory"][0]["actor"] != admin_claims["sub"]:
        raise AssertionError("Initial draft or audited actor is incorrect")
    expect_status("draft hidden from public", call("GET", f"{public}/{identifier}")[0], 404)
    expect_status("draft visible to admin", call("GET", f"{admin}/{identifier}", bearer=authorized)[0], 200)
    expect_status("activation", call("POST", f"{admin}/{identifier}/activate", bearer=authorized)[0], 200)
    expect_status("active product public", call("GET", f"{public}/{identifier}")[0], 200)
    status, updated = call(
        "PATCH", f"{admin}/{identifier}", body={"price": {"currency": "BRL", "amount": "149.90"}},
        bearer=authorized,
    )
    expect_status("price update", status, 200)
    if len(updated["priceHistory"]) != 2 or updated["priceHistory"][-1]["actor"] != admin_claims["sub"]:
        raise AssertionError("Changed price was not audited with validated actor")
    expect_status("archive", call("POST", f"{admin}/{identifier}/archive", bearer=authorized)[0], 200)
    expect_status("archived product hidden", call("GET", f"{public}/{identifier}")[0], 404)
    print("PASS local catalog smoke completed without printing tokens or credentials")


if __name__ == "__main__":
    try:
        run()
    except (AssertionError, KeyError, urllib.error.URLError, ValueError) as error:
        print(f"FAIL {type(error).__name__}: {error if isinstance(error, AssertionError) else 'local runtime unavailable or malformed'}", file=sys.stderr)
        sys.exit(1)
