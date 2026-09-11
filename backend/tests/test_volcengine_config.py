"""Unit tests for Volcengine AST authentication headers."""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.config import VolcengineConfig  # noqa: E402


class VolcengineConfigTests(unittest.TestCase):
    def test_api_key_auth_uses_new_header(self):
        config = VolcengineConfig(api_key=" api-key ", app_key="app-id", access_key="access")

        headers = config.build_headers("conn-id")

        self.assertEqual(headers["X-Api-Key"], "api-key")
        self.assertNotIn("X-Api-App-Id", headers)
        self.assertNotIn("X-Api-Access-Key", headers)

    def test_legacy_auth_uses_app_id_header(self):
        config = VolcengineConfig(app_key=" app-id ", access_key=" access ")

        headers = config.build_headers("conn-id")

        self.assertEqual(headers["X-Api-App-Id"], "app-id")
        self.assertEqual(headers["X-Api-Access-Key"], "access")
        self.assertNotIn("X-Api-App-Key", headers)


if __name__ == "__main__":
    unittest.main()
