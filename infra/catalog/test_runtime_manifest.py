"""Checks the local catalog stack without starting containers."""

import json
import os
from pathlib import Path
import subprocess
import unittest


ROOT = Path(__file__).resolve().parents[2]
COMPOSE = ROOT / "infra" / "catalog" / "compose.yaml"
REALM = ROOT / "infra" / "catalog" / "catalog-local-realm.json"


class RuntimeManifestTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        env = os.environ.copy()
        env.update(
            CATALOG_DB_PASSWORD="manifest-only-password",
            KC_BOOTSTRAP_ADMIN_PASSWORD="manifest-only-password",
        )
        result = subprocess.run(
            ["docker", "compose", "-f", str(COMPOSE), "config", "--format", "json"],
            cwd=ROOT,
            env=env,
            capture_output=True,
            text=True,
            check=False,
        )
        if result.returncode:
            raise AssertionError("Docker Compose rejected the catalog runtime manifest")
        cls.config = json.loads(result.stdout)

    def test_only_catalog_postgres_and_keycloak_run(self):
        self.assertEqual(set(self.config["services"]), {"catalog", "postgres", "keycloak"})

    def test_postgres_has_no_published_port(self):
        self.assertNotIn("ports", self.config["services"]["postgres"])

    def test_http_ports_bind_only_loopback(self):
        for service in ("catalog", "keycloak"):
            with self.subTest(service=service):
                ports = self.config["services"][service]["ports"]
                self.assertEqual(len(ports), 1)
                self.assertEqual(ports[0]["host_ip"], "127.0.0.1")

    def test_keycloak_local_identity_survives_container_recreation(self):
        mounts = self.config["services"]["keycloak"]["volumes"]
        self.assertTrue(any(
            mount["type"] == "volume" and mount["target"] == "/opt/keycloak/data"
            for mount in mounts
        ))

    def test_realm_contains_no_users_or_client_secrets(self):
        realm = json.loads(REALM.read_text(encoding="utf-8"))
        self.assertNotIn("users", realm)
        for client in realm["clients"]:
            with self.subTest(client=client["clientId"]):
                self.assertNotIn("secret", client)


if __name__ == "__main__":
    unittest.main()
