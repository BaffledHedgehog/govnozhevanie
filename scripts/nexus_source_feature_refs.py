"""Bounded, typed reference closure for configured and placed worldgen features.

This module handles JSON data only. It never imports mod code or consults Minecraft.
"""
from __future__ import annotations

import json
from dataclasses import dataclass
from typing import Any, Iterable

MAX_REFERENCE_DEPTH = 32
MAX_JSON_DEPTH = 128
MAX_EXPANDED_BYTES = 256 * 1024
MAX_REACHABLE_NODES = 4096
NATIVE_NAMESPACE = "minecraft:"


class FeatureReferenceError(ValueError):
    """A typed worldgen reference is cyclic, missing, malformed, or over budget."""


@dataclass(frozen=True)
class FeatureReachability:
    """Reachable IDs are separated by registry kind; equal strings are not equal nodes."""

    configured_ids: frozenset[str]
    placed_ids: frozenset[str]


class _Budget:
    def __init__(self) -> None:
        self.bytes = 0

    def visit(self, value: Any) -> None:
        self.bytes += 24
        if isinstance(value, str):
            self.bytes += len(value.encode("utf-8"))
        if self.bytes > MAX_EXPANDED_BYTES:
            raise FeatureReferenceError("expanded placed feature exceeds 256 KiB budget")


def _is_native_id(value: str) -> bool:
    # Unqualified Minecraft identifiers default to the minecraft namespace.
    return value.startswith(NATIVE_NAMESPACE) or ":" not in value


def _feature_type(value: Any) -> str | None:
    if not isinstance(value, dict):
        return None
    raw = value.get("type")
    if not isinstance(raw, str):
        return None
    return raw if ":" in raw else f"minecraft:{raw}"


def _json_copy(value: Any, budget: _Budget, json_depth: int) -> Any:
    if json_depth > MAX_JSON_DEPTH:
        raise FeatureReferenceError("feature JSON nesting exceeds 128")
    budget.visit(value)
    if isinstance(value, dict):
        return {key: _json_copy(child, budget, json_depth + 1) for key, child in value.items()}
    if isinstance(value, list):
        return [_json_copy(child, budget, json_depth + 1) for child in value]
    return value


class LibraryFeatureReferences:
    """Typed feature library with bounded inline expansion and reachability scans.

    ``configured`` and ``placed`` are independent registry maps. The same textual ID
    may exist once in each map without creating a false self-cycle.
    """

    def __init__(self, configured: dict[str, Any], placed: dict[str, Any]):
        if not isinstance(configured, dict) or not isinstance(placed, dict):
            raise TypeError("configured and placed libraries must be ID-to-JSON dictionaries")
        self.configured = configured
        self.placed_features = placed

    def placed(self, value: str | dict[str, Any]) -> dict[str, Any] | str:
        """Return an inline placed-feature JSON object for an ID or raw definition."""
        budget = _Budget()
        if isinstance(value, str):
            result = self._placed_id(value, (), 0, 0, budget)
        elif isinstance(value, dict):
            result = self._placed_object(value, (), 0, 0, budget)
        else:
            raise FeatureReferenceError("placed feature root must be an ID or JSON object")
        if not isinstance(result, (dict, str)):
            raise FeatureReferenceError("placed feature expansion did not produce an object or native ID")
        self._check_expanded_size(result)
        return result

    def reachable(self, placed_roots: Iterable[str] | None = None,
                  configured_roots: Iterable[str] = ()) -> FeatureReachability:
        """Collect the transitive typed closure from selected roots, without expansion.

        With no placed roots, all source placed definitions are treated as roots. This
        is useful before promoting configured definitions as orphan placed features.
        """
        configured_seen: set[str] = set()
        placed_seen: set[str] = set()
        if placed_roots is None:
            placed_roots = self.placed_features.keys()
        for feature_id in placed_roots:
            self._visit_placed_id(feature_id, (), 0, configured_seen, placed_seen)
        for feature_id in configured_roots:
            self._visit_configured_id(feature_id, (), 0, configured_seen, placed_seen)
        return FeatureReachability(frozenset(configured_seen), frozenset(placed_seen))

    def orphan_configured_ids(self, placed_roots: Iterable[str] | None = None) -> set[str]:
        """Configured definitions safe to consider for explicit orphan promotion."""
        closure = self.reachable(placed_roots)
        return set(self.configured) - set(closure.configured_ids)

    def _placed_id(self, feature_id: str, stack: tuple[tuple[str, str], ...],
                   ref_depth: int, json_depth: int, budget: _Budget) -> dict[str, Any] | str:
        if feature_id not in self.placed_features:
            if _is_native_id(feature_id):
                budget.visit(feature_id)
                return feature_id
            raise FeatureReferenceError(f"missing external placed_feature reference: {feature_id}")
        key = ("placed", feature_id)
        self._enter(key, stack, ref_depth)
        return self._placed_object(self.placed_features[feature_id], (*stack, key), ref_depth + 1,
                                   json_depth + 1, budget)

    def _placed_object(self, value: Any, stack: tuple[tuple[str, str], ...],
                       ref_depth: int, json_depth: int, budget: _Budget) -> dict[str, Any]:
        if json_depth > MAX_JSON_DEPTH:
            raise FeatureReferenceError("feature JSON nesting exceeds 128")
        if not isinstance(value, dict):
            raise FeatureReferenceError("placed feature definition must be an object")
        budget.visit(value)
        result: dict[str, Any] = {}
        for key, child in value.items():
            if key == "feature":
                if isinstance(child, str):
                    result[key] = self._configured_id(child, stack, ref_depth + 1,
                                                      json_depth + 1, budget)
                elif isinstance(child, dict):
                    result[key] = self._configured_object(child, stack, ref_depth + 1,
                                                          json_depth + 1, budget)
                else:
                    raise FeatureReferenceError("placed feature has a non-object/non-ID configured feature")
            else:
                result[key] = _json_copy(child, budget, json_depth + 1)
        if "feature" not in value:
            raise FeatureReferenceError("placed feature has no configured feature reference")
        return result

    def _configured_id(self, feature_id: str, stack: tuple[tuple[str, str], ...],
                       ref_depth: int, json_depth: int, budget: _Budget) -> dict[str, Any] | str:
        if feature_id not in self.configured:
            if _is_native_id(feature_id):
                budget.visit(feature_id)
                return feature_id
            raise FeatureReferenceError(f"missing external configured_feature reference: {feature_id}")
        key = ("configured", feature_id)
        self._enter(key, stack, ref_depth)
        return self._configured_object(self.configured[feature_id], (*stack, key), ref_depth + 1,
                                       json_depth + 1, budget)

    def _configured_object(self, value: Any, stack: tuple[tuple[str, str], ...],
                           ref_depth: int, json_depth: int, budget: _Budget) -> dict[str, Any]:
        if json_depth > MAX_JSON_DEPTH:
            raise FeatureReferenceError("feature JSON nesting exceeds 128")
        if not isinstance(value, dict):
            raise FeatureReferenceError("configured feature definition must be an object")
        budget.visit(value)
        feature_type = _feature_type(value)
        if feature_type is None:
            raise FeatureReferenceError("configured feature has no string type")
        # Older source files wrap codec fields in `config`; keep that wrapper and
        # apply typed reference rules only inside that feature's config object.
        if "config" in value:
            config = value["config"]
            if not isinstance(config, dict):
                raise FeatureReferenceError(f"{feature_type} config wrapper is not an object")
            result = {key: _json_copy(child, budget, json_depth + 1)
                      for key, child in value.items() if key != "config"}
            result["config"] = self._configured_payload(feature_type, config, stack,
                                                        ref_depth, json_depth + 1, budget)
            return result
        return self._configured_payload(feature_type, value, stack, ref_depth, json_depth, budget)

    def _configured_payload(self, feature_type: str, payload: dict[str, Any],
                            stack: tuple[tuple[str, str], ...], ref_depth: int,
                            json_depth: int, budget: _Budget) -> dict[str, Any]:
        if feature_type == "minecraft:random_selector":
            return self._transform_selector_payload(payload, stack, ref_depth, json_depth, budget,
                                                    array_mode="chance", include_default=True)
        if feature_type in {"minecraft:simple_random_selector", "minecraft:overlay", "minecraft:sequence"}:
            return self._transform_selector_payload(payload, stack, ref_depth, json_depth, budget,
                                                    array_mode="placed", include_default=False)
        if feature_type == "minecraft:weighted_random_selector":
            return self._transform_selector_payload(payload, stack, ref_depth, json_depth, budget,
                                                    array_mode="weighted", include_default=False)

        result: dict[str, Any] = {}
        if feature_type == "minecraft:random_boolean_selector":
            for key, child in payload.items():
                if key in {"feature_true", "feature_false"}:
                    result[key] = self._placed_ref(child, stack, ref_depth + 1, json_depth + 1, budget)
                else:
                    result[key] = _json_copy(child, budget, json_depth + 1)
            return result

        placed_field: str | None = None
        if feature_type in {"minecraft:random_patch", "minecraft:flower"}:
            placed_field = "feature"
        elif feature_type == "minecraft:vegetation_patch":
            placed_field = "vegetation_feature"
        elif feature_type == "minecraft:root_system":
            placed_field = "feature"
        for key, child in payload.items():
            if placed_field == key:
                result[key] = self._placed_ref(child, stack, ref_depth + 1, json_depth + 1, budget)
            else:
                result[key] = _json_copy(child, budget, json_depth + 1)
        return result

    def _transform_selector_payload(self, payload: dict[str, Any], stack: tuple[tuple[str, str], ...],
                                    ref_depth: int, json_depth: int, budget: _Budget,
                                    array_mode: str, include_default: bool) -> dict[str, Any]:
        result: dict[str, Any] = {}
        for key, child in payload.items():
            if key == "features":
                if not isinstance(child, list):
                    raise FeatureReferenceError("selector features must be an array")
                transformed = []
                for entry in child:
                    if array_mode == "chance":
                        if not isinstance(entry, dict) or "feature" not in entry:
                            raise FeatureReferenceError("random_selector entry has no placed feature field")
                        changed = {field: (self._placed_ref(item, stack, ref_depth + 1,
                                                           json_depth + 1, budget)
                                           if field == "feature" else _json_copy(item, budget, json_depth + 1))
                                   for field, item in entry.items()}
                        transformed.append(changed)
                    elif isinstance(entry, dict) and "data" in entry:
                        transformed.append({field: (self._placed_ref(item, stack, ref_depth + 1,
                                                                      json_depth + 1, budget)
                                                    if field == "data" else _json_copy(item, budget, json_depth + 1))
                                            for field, item in entry.items()})
                    elif isinstance(entry, dict) and "feature" in entry:
                        transformed.append({field: (self._placed_ref(item, stack, ref_depth + 1,
                                                                      json_depth + 1, budget)
                                                    if field == "feature" else _json_copy(item, budget, json_depth + 1))
                                            for field, item in entry.items()})
                    else:
                        transformed.append(self._placed_ref(entry, stack, ref_depth + 1,
                                                            json_depth + 1, budget))
                result[key] = transformed
            elif include_default and key == "default":
                result[key] = self._placed_ref(child, stack, ref_depth + 1, json_depth + 1, budget)
            else:
                result[key] = _json_copy(child, budget, json_depth + 1)
        if "features" not in payload:
            raise FeatureReferenceError("selector has no features array")
        return result

    def _placed_ref(self, value: Any, stack: tuple[tuple[str, str], ...],
                    ref_depth: int, json_depth: int, budget: _Budget) -> Any:
        if isinstance(value, str):
            return self._placed_id(value, stack, ref_depth, json_depth, budget)
        if isinstance(value, dict):
            # Some legacy placed-feature holders are already inline objects.
            return self._placed_object(value, stack, ref_depth, json_depth, budget)
        raise FeatureReferenceError("placed-feature reference must be an ID or inline object")

    def _visit_placed_id(self, feature_id: str, stack: tuple[tuple[str, str], ...],
                         ref_depth: int, configured_seen: set[str], placed_seen: set[str]) -> None:
        if feature_id not in self.placed_features:
            if _is_native_id(feature_id):
                return
            raise FeatureReferenceError(f"missing external placed_feature reference: {feature_id}")
        key = ("placed", feature_id)
        self._enter(key, stack, ref_depth)
        placed_seen.add(feature_id)
        self._check_reachability_size(configured_seen, placed_seen)
        raw = self.placed_features[feature_id]
        if not isinstance(raw, dict) or not isinstance(raw.get("feature"), (str, dict)):
            raise FeatureReferenceError(f"placed feature {feature_id} has no configured feature")
        feature = raw["feature"]
        if isinstance(feature, str):
            self._visit_configured_id(feature, (*stack, key), ref_depth + 1, configured_seen, placed_seen)
        else:
            self._visit_configured_inline(feature, (*stack, key), ref_depth + 1, configured_seen, placed_seen)

    def _visit_configured_id(self, feature_id: str, stack: tuple[tuple[str, str], ...],
                             ref_depth: int, configured_seen: set[str], placed_seen: set[str]) -> None:
        if feature_id not in self.configured:
            if _is_native_id(feature_id):
                return
            raise FeatureReferenceError(f"missing external configured_feature reference: {feature_id}")
        key = ("configured", feature_id)
        self._enter(key, stack, ref_depth)
        configured_seen.add(feature_id)
        self._check_reachability_size(configured_seen, placed_seen)
        self._visit_configured_refs(self.configured[feature_id], (*stack, key), ref_depth + 1,
                                    configured_seen, placed_seen)

    def _visit_configured_inline(self, value: dict[str, Any], stack: tuple[tuple[str, str], ...],
                                 ref_depth: int, configured_seen: set[str], placed_seen: set[str]) -> None:
        self._visit_configured_refs(value, stack, ref_depth, configured_seen, placed_seen)

    def _visit_configured_refs(self, value: Any, stack: tuple[tuple[str, str], ...], ref_depth: int,
                               configured_seen: set[str], placed_seen: set[str]) -> None:
        if not isinstance(value, dict):
            raise FeatureReferenceError("configured feature definition must be an object")
        feature_type = _feature_type(value)
        if feature_type is None:
            raise FeatureReferenceError("configured feature has no string type")
        payload = value.get("config") if isinstance(value.get("config"), dict) else value
        refs: list[Any] = []
        if feature_type == "minecraft:random_selector":
            entries = payload.get("features", [])
            if isinstance(entries, list):
                refs.extend(entry.get("feature") for entry in entries if isinstance(entry, dict))
            refs.append(payload.get("default"))
        elif feature_type in {"minecraft:simple_random_selector", "minecraft:overlay", "minecraft:sequence"}:
            refs.extend(self._placed_entries(payload.get("features", []), weighted=False))
        elif feature_type == "minecraft:weighted_random_selector":
            refs.extend(self._placed_entries(payload.get("features", []), weighted=True))
        elif feature_type == "minecraft:random_boolean_selector":
            refs.extend([payload.get("feature_true"), payload.get("feature_false")])
        elif feature_type in {"minecraft:random_patch", "minecraft:flower", "minecraft:root_system"}:
            refs.append(payload.get("feature"))
        elif feature_type == "minecraft:vegetation_patch":
            refs.append(payload.get("vegetation_feature"))
        for ref in refs:
            if ref is None:
                continue
            if isinstance(ref, str):
                self._visit_placed_id(ref, stack, ref_depth + 1, configured_seen, placed_seen)
            elif isinstance(ref, dict):
                if "feature" in ref and isinstance(ref["feature"], str):
                    self._visit_placed_id(ref["feature"], stack, ref_depth + 1, configured_seen, placed_seen)
                elif "data" in ref and isinstance(ref["data"], str):
                    self._visit_placed_id(ref["data"], stack, ref_depth + 1, configured_seen, placed_seen)
                else:
                    self._visit_placed_ref_inline(ref, stack, ref_depth + 1, configured_seen, placed_seen)
            else:
                raise FeatureReferenceError(f"{feature_type} has a malformed placed-feature reference")

    def _visit_placed_ref_inline(self, value: dict[str, Any], stack: tuple[tuple[str, str], ...],
                                 ref_depth: int, configured_seen: set[str], placed_seen: set[str]) -> None:
        if not isinstance(value.get("feature"), (str, dict)):
            raise FeatureReferenceError("inline placed feature has no configured feature")
        feature = value["feature"]
        if isinstance(feature, str):
            self._visit_configured_id(feature, stack, ref_depth + 1, configured_seen, placed_seen)
        else:
            self._visit_configured_inline(feature, stack, ref_depth + 1, configured_seen, placed_seen)

    @staticmethod
    def _placed_entries(value: Any, weighted: bool) -> list[Any]:
        if not isinstance(value, list):
            return []
        refs: list[Any] = []
        for entry in value:
            if isinstance(entry, dict):
                key = "data" if "data" in entry else "feature"
                refs.append(entry.get(key))
            else:
                refs.append(entry)
        return refs

    @staticmethod
    def _enter(key: tuple[str, str], stack: tuple[tuple[str, str], ...], ref_depth: int) -> None:
        if ref_depth > MAX_REFERENCE_DEPTH:
            raise FeatureReferenceError("typed feature reference depth exceeds 32")
        if key in stack:
            chain = " -> ".join(f"{kind}:{feature_id}" for kind, feature_id in (*stack, key))
            raise FeatureReferenceError(f"typed feature reference cycle: {chain}")

    @staticmethod
    def _check_expanded_size(value: Any) -> None:
        encoded = json.dumps(value, ensure_ascii=False, sort_keys=True,
                             separators=(",", ":")).encode("utf-8")
        if len(encoded) > MAX_EXPANDED_BYTES:
            raise FeatureReferenceError("expanded placed feature exceeds 256 KiB budget")

    @staticmethod
    def _check_reachability_size(configured: set[str], placed: set[str]) -> None:
        if len(configured) + len(placed) > MAX_REACHABLE_NODES:
            raise FeatureReferenceError("feature dependency closure exceeds 4,096 typed IDs")


def library_feature_references(configured: dict[str, Any], placed: dict[str, Any]) -> LibraryFeatureReferences:
    """Factory spelling for callers that prefer a function over the class constructor."""
    return LibraryFeatureReferences(configured, placed)


# Preserve the requested camelCase API as a small compatibility alias for Java-adjacent callers.
libraryFeatureReferences = library_feature_references

