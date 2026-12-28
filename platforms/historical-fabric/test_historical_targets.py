"""Network-free checks of the published historical loader profiles and mapping pins."""
from itertools import product
from pathlib import Path
from types import SimpleNamespace
import unittest

from matrix import targets
from server_libraries import ORNITHE_BETA, ORNITHE_GAMES, beta_mappings_path, ornithe_versions, pins


def select(target=None, *, ranged=False, staged=False):
    return targets(SimpleNamespace(target=target, ranged_ornithe=ranged, release_assets=staged))


class HistoricalTargets(unittest.TestCase):
    def test_both_ornithe_generations_on_both_loaders(self):
        expected = set(product(("fabric", "quilt"), ("Ornithe", "OrnitheGen1"), ORNITHE_GAMES))
        self.assertCountEqual(select(ranged=True), expected)
        self.assertEqual(ornithe_versions(), [
            "1.0.0-beta.7", "1.0.0-beta.7.2", "1.0.0-beta.7.3",
            "1.7.6", "1.7.7", "1.7.8", "1.7.9", "1.7.10",
        ])
        self.assertEqual(len({beta_mappings_path(v) for v in ORNITHE_BETA}), len(ORNITHE_BETA))

    def test_individual_files_remain_version_specific(self):
        self.assertEqual(len(select()), 10)
        self.assertEqual(select("fabric-Ornithe-b1.7"), [])
        self.assertEqual(select("fabric-Ornithe-b1.7", ranged=True), [("fabric", "Ornithe", "b1.7")])
        self.assertEqual(len(select("b1.7", staged=True)), 4)
        self.assertEqual(select("fabric-Babric-b1.7.2", staged=True), [])
        self.assertCountEqual(select("1.7.9", staged=True), [
            *select("1.7.9", ranged=True), ("fabric", "LegacyFabric", "1.7.9"),
        ])

    def test_server_and_mapping_artifacts_are_pinned(self):
        for _, platform, game in select(staged=True):
            with self.subTest(platform=platform, game=game):
                scopes = [f"{platform}-{game}"]
                if game != "1.7.10":
                    scopes.append(f"server-{game}")
                for scope in scopes:
                    (digest, url), = pins({scope})
                    self.assertRegex(digest, r"^[a-f0-9]{64}$")
                    self.assertTrue(url.startswith("https://") and Path(url).suffix == ".jar")


if __name__ == "__main__":
    unittest.main()
