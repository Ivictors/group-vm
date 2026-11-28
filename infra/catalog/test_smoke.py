"""Focused tests for the startup behavior of the real HTTP smoke."""

import unittest
from unittest.mock import patch

import smoke


class SmokeStartupTest(unittest.TestCase):
    def test_waits_through_unavailable_and_not_ready_responses(self):
        with patch.object(smoke, "call", side_effect=[
            OSError("starting"), (503, None), (200, None)
        ]) as request, patch.object(smoke.time, "sleep"):
            smoke.wait_http("catalog", "http://127.0.0.1/health", timeout=5)
        self.assertEqual(request.call_count, 3)

    def test_times_out_without_hiding_unready_stack(self):
        with patch.object(smoke, "call", return_value=(503, None)), \
                patch.object(smoke.time, "sleep"), \
                patch.object(smoke.time, "monotonic", side_effect=[0, 0, 2, 4, 6]):
            with self.assertRaisesRegex(AssertionError, "not ready"):
                smoke.wait_http("catalog", "http://127.0.0.1/health", timeout=5)


if __name__ == "__main__":
    unittest.main()
