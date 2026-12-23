#!/usr/bin/env python3
"""Regression checks for the bounded typed Nexus feature-reference helper."""
from __future__ import annotations

import unittest

from nexus_source_feature_refs import FeatureReferenceError, libraryFeatureReferences


class FeatureReferenceTests(unittest.TestCase):
    def test_equal_configured_and_placed_ids_are_distinct(self) -> None:
        library = libraryFeatureReferences(
            {"same": {"type": "minecraft:single_block", "config": {"state": {"Name": "minecraft:stone"}}}},
            {"same": {"feature": "same", "placement": []},
             "vanilla": {"feature": "minecraft:unavailable_in_source", "placement": []}},
        )
        expanded = library.placed("same")
        self.assertEqual(expanded["feature"]["type"], "minecraft:single_block")
        self.assertEqual(library.placed("vanilla")["feature"], "minecraft:unavailable_in_source")
        closure = library.reachable(["same"])
        self.assertEqual(closure.configured_ids, frozenset({"same"}))
        self.assertEqual(closure.placed_ids, frozenset({"same"}))

    def test_nested_selector_and_patch_closure_prevents_orphan_promotion(self) -> None:
        configured = {
            "root": {"type": "minecraft:random_selector", "config": {
                "features": [{"chance": 0.5, "feature": "branch"}], "default": "fallback"}},
            "branch": {"type": "minecraft:random_patch", "config": {
                "feature": "leaf_placed", "tries": 4}},
            "leaf": {"type": "minecraft:single_block", "config": {"state": {"Name": "minecraft:flowering_azalea"}}},
            "fallback": {"type": "minecraft:single_block", "config": {"state": {"Name": "minecraft:stone"}}},
            "unreachable": {"type": "minecraft:single_block", "config": {"state": {"Name": "minecraft:dirt"}}},
        }
        placed = {
            "root_placed": {"feature": "root", "placement": []},
            "branch": {"feature": "branch", "placement": []},
            "fallback": {"feature": "fallback", "placement": []},
            "leaf_placed": {"feature": "leaf", "placement": []},
        }
        library = libraryFeatureReferences(configured, placed)
        expanded = library.placed("root_placed")
        nested_patch = expanded["feature"]["config"]["features"][0]["feature"]
        self.assertEqual(nested_patch["feature"]["config"]["feature"]["feature"]["type"],
                         "minecraft:single_block")
        closure = library.reachable(["root_placed"])
        self.assertEqual(closure.configured_ids, frozenset(configured) - {"unreachable"})
        self.assertEqual(library.orphan_configured_ids(["root_placed"]), {"unreachable"})

    def test_missing_external_reference_is_controlled(self) -> None:
        self.assertEqual(
            libraryFeatureReferences({}, {"native": {"feature": "minecraft:vanilla_feature", "placement": []}})
            .placed("native")["feature"], "minecraft:vanilla_feature")
        with self.assertRaisesRegex(FeatureReferenceError, "missing external placed_feature reference"):
            libraryFeatureReferences(
                {"root": {"type": "minecraft:simple_random_selector", "config": {"features": ["missing:feature"]}}},
                {"root_placed": {"feature": "root", "placement": []}},
            ).placed("root_placed")

    def test_typed_cycle_is_controlled(self) -> None:
        library = libraryFeatureReferences(
            {"loop": {"type": "minecraft:random_patch", "config": {"feature": "placed_loop"}}},
            {"placed_loop": {"feature": "loop", "placement": []}},
        )
        with self.assertRaisesRegex(FeatureReferenceError, "typed feature reference cycle"):
            library.placed("placed_loop")

    def test_malformed_placed_root_is_controlled(self) -> None:
        library = libraryFeatureReferences({}, {"malformed": {"placement": []}})
        with self.assertRaisesRegex(FeatureReferenceError, "placed feature has no configured feature reference"):
            library.placed("malformed")

    def test_reference_depth_limit(self) -> None:
        configured = {}
        placed = {"p0": {"feature": "c0", "placement": []}}
        for index in range(18):
            configured[f"c{index}"] = {"type": "minecraft:random_patch", "config": {"feature": f"p{index + 1}"}}
            placed[f"p{index + 1}"] = {"feature": f"c{index + 1}", "placement": []}
        configured["c18"] = {"type": "minecraft:single_block", "config": {"state": {"Name": "minecraft:stone"}}}
        with self.assertRaisesRegex(FeatureReferenceError, "reference depth exceeds 32"):
            libraryFeatureReferences(configured, placed).placed("p0")

    def test_expanded_byte_limit(self) -> None:
        raw = {"feature": "minecraft:single_block", "placement": [{"payload": "x" * (256 * 1024 + 1)}]}
        with self.assertRaisesRegex(FeatureReferenceError, "256 KiB budget"):
            libraryFeatureReferences({}, {}).placed(raw)

    def test_json_depth_limit(self) -> None:
        nested = "leaf"
        for _ in range(130):
            nested = [nested]
        raw = {"feature": "minecraft:single_block", "placement": nested}
        with self.assertRaisesRegex(FeatureReferenceError, "JSON nesting exceeds 128"):
            libraryFeatureReferences({}, {}).placed(raw)


if __name__ == "__main__":
    unittest.main(verbosity=2)
