#!/usr/bin/env python3
"""Export world-space Ronin poses into the current Blockbench project.

Input JSON: {"clips": {name: [{"time": seconds, "bones": {
  bone_name: {"position": [x,y,z] blocks, "rotation": [qx,qy,qz,qw]}
}}]}}

The selected model is overwritten unless --output supplies another path. Poses are
sampled at 20 Hz and written as native Blockbench position/rotation channels.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import sys
import uuid
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_MODEL = ROOT / "docs/models/ronin.bbmodel"
FPS = 20
EPS = 1e-10
FACE_NAMES = ("north", "east", "south", "west", "up", "down")


def vadd(a, b):
    return [a[i] + b[i] for i in range(3)]


def vsub(a, b):
    return [a[i] - b[i] for i in range(3)]


def vscale(a, k):
    return [x * k for x in a]


def qnorm(q):
    n = math.sqrt(sum(x * x for x in q))
    if n < EPS:
        raise ValueError("zero-length quaternion")
    return [x / n for x in q]


def qconj(q):
    return [-q[0], -q[1], -q[2], q[3]]


def qmul(a, b):
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return [aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw,
            aw * bw - ax * bx - ay * by - az * bz]


def qrotate(q, p):
    u = q[:3]
    uv = [u[1] * p[2] - u[2] * p[1],
          u[2] * p[0] - u[0] * p[2],
          u[0] * p[1] - u[1] * p[0]]
    uuv = [u[1] * uv[2] - u[2] * uv[1],
           u[2] * uv[0] - u[0] * uv[2],
           u[0] * uv[1] - u[1] * uv[0]]
    return vadd(p, vadd(vscale(uv, 2 * q[3]), vscale(uuv, 2)))


def qfrom_euler_zyx(degrees):
    # Three.js ZYX Euler: R = Rz * Ry * Rx.
    x, y, z = (math.radians(a) / 2 for a in degrees)
    sx, cx = math.sin(x), math.cos(x)
    sy, cy = math.sin(y), math.cos(y)
    sz, cz = math.sin(z), math.cos(z)
    return qnorm([sx * cy * cz - cx * sy * sz,
                  cx * sy * cz + sx * cy * sz,
                  cx * cy * sz - sx * sy * cz,
                  cx * cy * cz + sx * sy * sz])


def qeuler_zyx(q):
    # Matrix terms for Rz * Ry * Rx, matching THREE.Euler(..., 'ZYX').
    x, y, z, w = qnorm(q)
    m11 = 1 - 2 * (y * y + z * z)
    m21 = 2 * (x * y + z * w)
    m31 = 2 * (x * z - y * w)
    m32 = 2 * (y * z + x * w)
    m33 = 1 - 2 * (x * x + y * y)
    ey = math.asin(max(-1.0, min(1.0, -m31)))
    if abs(m31) < 0.9999999:
        ex = math.atan2(m32, m33)
        ez = math.atan2(m21, m11)
    else:
        # Match the stable singular branch used by Three.js.
        m12 = 2 * (x * y - z * w)
        m22 = 1 - 2 * (x * x + z * z)
        ex = math.atan2(-m12, m22)
        ez = 0.0
    return [math.degrees(ex), math.degrees(ey), math.degrees(ez)]


def qslerp(a, b, t):
    a, b = qnorm(a), qnorm(b)
    dot = sum(a[i] * b[i] for i in range(4))
    if dot < 0:
        b, dot = [-x for x in b], -dot
    if dot > 0.9995:
        return qnorm([a[i] + t * (b[i] - a[i]) for i in range(4)])
    theta = math.acos(max(-1.0, min(1.0, dot)))
    den = math.sin(theta)
    return qnorm([math.sin((1 - t) * theta) / den * a[i] +
                  math.sin(t * theta) / den * b[i] for i in range(4)])


def angular_distance(a, b):
    dot = abs(sum(x * y for x, y in zip(qnorm(a), qnorm(b))))
    return 2 * math.acos(max(-1.0, min(1.0, dot)))


def round_vec(v):
    return [round(0.0 if abs(x) < 5e-10 else x, 6) for x in v]


def get_rig(model):
    groups = {g["name"]: g for g in model["groups"]}
    by_id = {g["uuid"]: g for g in model["groups"]}
    parents = {}

    def visit(items, parent=None):
        for item in items:
            if isinstance(item, str):
                continue
            group = by_id.get(item.get("uuid"))
            if group:
                parents[group["name"]] = parent
                visit(item.get("children", []), group["name"])

    visit(model["outliner"])
    if set(parents) != set(groups):
        raise ValueError("model outliner does not resolve every group")
    if "root" not in groups or parents["root"] is not None:
        raise ValueError("expected a top-level root group")
    return groups, parents


def rest_world(groups, parents):
    result = {"root": ([0.0, 0.0, 0.0], [0.0, 0.0, 0.0, 1.0])}
    pending = set(groups) - {"root"}
    while pending:
        progressed = False
        for name in list(pending):
            parent = parents[name]
            if parent not in result:
                continue
            pg, pq = result[parent]
            local = vsub(groups[name]["origin"], groups[parent]["origin"])
            pos = vadd(pg, qrotate(pq, local))
            rot = qmul(pq, qfrom_euler_zyx(groups[name].get("rotation", [0, 0, 0])))
            result[name] = (pos, qnorm(rot))
            pending.remove(name)
            progressed = True
        if not progressed:
            raise ValueError("cyclic or disconnected model group hierarchy")
    return result


def normalize_input(data, groups):
    if not isinstance(data, dict) or not isinstance(data.get("clips"), dict):
        raise ValueError('input must be an object containing a "clips" object')
    clips = data["clips"]
    unknown_clips = set(clips) - {a["name"] for a in _model_animations}
    missing_clips = {a["name"] for a in _model_animations} - set(clips)
    if unknown_clips or missing_clips:
        raise ValueError(f"clip names mismatch; missing={sorted(missing_clips)}, "
                         f"unknown={sorted(unknown_clips)}")
    result = {}
    valid_bones = set(groups) - {"root"}
    for clip_name, frames in clips.items():
        if not isinstance(frames, list) or not frames:
            raise ValueError(f"clip {clip_name!r} must have at least one sample")
        normalized = []
        previous_time = -1.0
        for index, frame in enumerate(frames):
            if not isinstance(frame, dict) or not isinstance(frame.get("bones", {}), dict):
                raise ValueError(f"{clip_name}[{index}] must contain a bones object")
            time = float(frame.get("time", -1))
            if not math.isfinite(time) or time < 0 or time <= previous_time:
                raise ValueError(f"{clip_name}[{index}].time must be finite, >=0, "
                                 "and strictly increasing")
            previous_time = time
            bones = {}
            for name, pose in frame.get("bones", {}).items():
                name = "head" if name in ("eyes", "eyes_emissive") else name
                if name == "root" or name not in valid_bones:
                    raise ValueError(f"unknown or unsupported bone {name!r} in {clip_name}")
                if not isinstance(pose, dict) or "position" not in pose or "rotation" not in pose:
                    raise ValueError(f"{clip_name}[{index}].bones.{name} needs position and rotation")
                pos, rot = pose["position"], pose["rotation"]
                if len(pos) != 3 or len(rot) != 4:
                    raise ValueError(f"{clip_name}[{index}].bones.{name} has invalid vector size")
                pos = [float(x) * 16 for x in pos]
                rot = [float(x) for x in rot]
                if not all(math.isfinite(x) for x in pos + rot):
                    raise ValueError(f"non-finite transform in {clip_name}[{index}].{name}")
                bones[name] = (pos, qnorm(rot))
            normalized.append((time, bones))
        result[clip_name] = normalized
    return result


def explicit_pose(track, name, time):
    samples = [(t, bones[name]) for t, bones in track if name in bones]
    if not samples or time < samples[0][0]:
        return None
    if time >= samples[-1][0]:
        return samples[-1][1]
    for (ta, a), (tb, b) in zip(samples, samples[1:]):
        if ta <= time <= tb:
            u = (time - ta) / (tb - ta)
            pos = [a[0][i] + (b[0][i] - a[0][i]) * u for i in range(3)]
            return pos, qslerp(a[1], b[1], u)
    return None


def pose_world(track, time, groups, parents, rest):
    result = {"root": rest["root"]}
    pending = set(groups) - {"root"}
    while pending:
        progressed = False
        for name in list(pending):
            parent = parents[name]
            if parent not in result:
                continue
            explicit = explicit_pose(track, name, time)
            if explicit:
                result[name] = explicit
            else:
                pg, pq = result[parent]
                local = vsub(groups[name]["origin"], groups[parent]["origin"])
                local_q = qfrom_euler_zyx(groups[name].get("rotation", [0, 0, 0]))
                result[name] = (vadd(pg, qrotate(pq, local)), qmul(pq, local_q))
            pending.remove(name)
            progressed = True
        if not progressed:
            raise ValueError("could not resolve bone poses")
    return result


def sample_times(duration):
    ticks = int(math.floor(duration * FPS + 1e-9))
    times = [i / FPS for i in range(ticks + 1)]
    if not times or abs(times[-1] - duration) > 1e-8:
        times.append(duration)
    return times


def nearest_angle(value, previous):
    return value + 360 * round((previous - value) / 360)


def make_keyframe(channel, time, values):
    return {"channel": channel, "uuid": str(uuid.uuid4()), "time": round(time, 6),
            "color": -1, "interpolation": "linear",
            "data_points": [{axis: value for axis, value in zip("xyz", round_vec(values))}]}


def export_clip(animation, track, groups, parents, rest):
    duration = track[-1][0]
    times = sample_times(duration)
    # Samples describe frame starts, so the final sample also occupies one tick.
    animation["length"] = round(duration + 1 / FPS, 6)
    animation["snapping"] = FPS
    animation["animators"] = {}
    errors = []
    key_count = 0
    world_samples = [pose_world(track, t, groups, parents, rest) for t in times]
    for name in groups:
        if name == "root":
            continue
        group = groups[name]
        parent = parents[name]
        bind_rot = group.get("rotation", [0, 0, 0])
        bind_q = qfrom_euler_zyx(bind_rot)
        keyframes = []
        previous_euler = None
        max_position_error = 0.0
        max_rotation_error = 0.0
        for time, world in zip(times, world_samples):
            desired_pos, desired_q = world[name]
            parent_pos, parent_q = world[parent]
            local_pos = qrotate(qconj(parent_q), vsub(desired_pos, parent_pos))
            bind_local_pos = vsub(group["origin"], groups[parent]["origin"])
            position_delta = vsub(local_pos, bind_local_pos)
            local_q = qmul(qconj(parent_q), desired_q)
            euler = qeuler_zyx(local_q)
            if previous_euler is not None:
                euler = [nearest_angle(euler[i], previous_euler[i]) for i in range(3)]
            previous_euler = euler
            rotation_delta = [euler[i] - bind_rot[i] for i in range(3)]
            keyframes.append(make_keyframe("position", time, position_delta))
            keyframes.append(make_keyframe("rotation", time, rotation_delta))
            key_count += 2

            # Reconstruct the local transform from Blockbench's additive channels.
            reconstructed_local_q = qfrom_euler_zyx([bind_rot[i] + rotation_delta[i]
                                                      for i in range(3)])
            reconstructed_local_pos = vadd(bind_local_pos, position_delta)
            reconstructed_pos = vadd(parent_pos, qrotate(parent_q, reconstructed_local_pos))
            reconstructed_q = qmul(parent_q, reconstructed_local_q)
            max_position_error = max(max_position_error,
                                     math.sqrt(sum((a - b) ** 2 for a, b in
                                                   zip(reconstructed_pos, desired_pos))))
            max_rotation_error = max(max_rotation_error,
                                     angular_distance(reconstructed_q, desired_q))
        errors.append((max_position_error, max_rotation_error))
        animation["animators"][group["uuid"]] = {
            "name": name, "type": "bone", "keyframes": keyframes
        }
    max_pos = max((x[0] for x in errors), default=0.0)
    max_rot = max((x[1] for x in errors), default=0.0)
    return len(times), key_count, max_pos, max_rot


def runtime_model(model):
    """Convert authored Blockbench rig and raw keyframes for the Java runtime."""
    groups, parents = get_rig(model)
    # Validate that the source rig's rest pose resolves before serializing local transforms.
    rest_world(groups, parents)
    ordered = ordered_bones(model, groups)
    model_offsets = mesh_model_offsets(model, groups)
    indices = {name: index for index, name in enumerate(ordered)}
    bones = []
    for name in ordered:
        group = groups[name]
        parent = parents[name]
        offset = group["origin"] if parent is None else vsub(group["origin"], groups[parent]["origin"])
        bone = {
            "name": name,
            "parent": -1 if parent is None else indices[parent],
            "pivot": round_vec(offset),
            "rotation": round_vec(group.get("rotation", [0, 0, 0])),
        }
        if any(abs(value) > EPS for value in model_offsets[name]):
            bone["modelOffset"] = round_vec(model_offsets[name])
        limb_names = {
            "right_upper_arm", "right_lower_arm", "left_upper_arm", "left_lower_arm",
            "right_upper_leg", "right_lower_leg", "left_upper_leg", "left_lower_leg",
        }
        if name in limb_names:
            cubes = elements_by_bone(model, groups).get(name, [])
            if len(cubes) != 1:
                raise ValueError(f"limb bone {name!r} must have exactly one cube for joint metadata")
            cube = cubes[0]
            rotation = cube.get("rotation") or [0, 0, 0]
            if sum(abs(value) > EPS for value in rotation) > 1:
                raise ValueError(f"limb cube {cube.get('name')!r} needs a single-axis rotation")
            center_top = [(cube["from"][0] + cube["to"][0]) / 2,
                          max(cube["from"][1], cube["to"][1]),
                          (cube["from"][2] + cube["to"][2]) / 2]
            cube_origin = cube["origin"]
            rotated_top = vadd(cube_origin, qrotate(qfrom_euler_zyx(rotation),
                                                    vsub(center_top, cube_origin)))
            bone["joint"] = {
                "root": round_vec(vsub(rotated_top, group["origin"])),
                "rotation": round_vec(rotation),
                "length": round(abs(cube["to"][1] - cube["from"][1]), 6),
            }
        bones.append(bone)

    clips = {}
    for animation in model.get("animations", []):
        clip = {"length": float(animation["length"]), "loop": animation["loop"], "tracks": []}
        if clip["loop"] not in ("loop", "hold", "once"):
            raise ValueError(f"unsupported loop mode in {animation.get('name')!r}: {clip['loop']!r}")
        for animator in animation.get("animators", {}).values():
            name = animator.get("name")
            if name not in indices:
                raise ValueError(f"unknown animator bone {name!r} in {animation.get('name')!r}")
            channels = {}
            for key in animator.get("keyframes", []):
                channel = key.get("channel")
                if channel not in ("position", "rotation", "scale"):
                    raise ValueError(f"unsupported channel {channel!r} in {animation.get('name')!r}")
                interpolation = key.get("interpolation")
                if interpolation not in ("linear", "step", "catmullrom"):
                    raise ValueError(f"unsupported interpolation {interpolation!r} in {animation.get('name')!r}")
                points = key.get("data_points", [])
                if len(points) != 1:
                    raise ValueError(f"expected one numeric data point in {animation.get('name')!r}/{name}")
                try:
                    value = [float(points[0][axis]) for axis in ("x", "y", "z")]
                    time = float(key["time"])
                except (KeyError, TypeError, ValueError) as exc:
                    raise ValueError(f"invalid numeric key in {animation.get('name')!r}/{name}") from exc
                if not all(math.isfinite(x) for x in value + [time]):
                    raise ValueError(f"non-finite key in {animation.get('name')!r}/{name}")
                key_value = {"time": time, "value": round_vec(value), "interpolation": interpolation}
                channels.setdefault(channel, []).append(key_value)
            for channel, keys in channels.items():
                keys.sort(key=lambda item: item["time"])
                if any(a["time"] >= b["time"] for a, b in zip(keys, keys[1:])):
                    raise ValueError(f"duplicate or unordered {channel} times in {animation.get('name')!r}/{name}")
            if channels:
                clip["tracks"].append({"bone": indices[name], **channels})
        clips[animation["name"]] = clip
    return {"bones": bones, "clips": clips}


def ordered_bones(model, groups):
    """Return bone names in parent-first Blockbench outliner order."""
    group_by_id = {group["uuid"]: group["name"] for group in groups.values()}
    result = []

    def visit(items):
        for item in items:
            if isinstance(item, str):
                continue
            name = group_by_id.get(item.get("uuid"))
            if name is not None:
                result.append(name)
                visit(item.get("children", []))

    visit(model.get("outliner", []))
    if len(result) != len(groups) or set(result) != set(groups):
        raise ValueError("outliner does not resolve every rig bone exactly once")
    return result


def elements_by_bone(model, groups):
    group_by_id = {group["uuid"]: group["name"] for group in groups.values()}
    element_by_id = {element["uuid"]: element for element in model.get("elements", [])}
    result = {name: [] for name in groups}

    def visit(items, bone=None):
        for item in items:
            if isinstance(item, str):
                element = element_by_id.get(item)
                if element is not None:
                    if element.get("type", "cube") != "cube":
                        raise ValueError(f"unsupported non-cube element {element.get('name')!r}")
                    if bone is None:
                        raise ValueError(f"element {element.get('name')!r} is outside a bone")
                    result[bone].append(element)
                continue
            child_bone = group_by_id.get(item.get("uuid"), bone)
            visit(item.get("children", []), child_bone)

    visit(model.get("outliner", []))
    if sum(map(len, result.values())) != len(element_by_id):
        raise ValueError("outliner does not resolve every model element")
    return result


def mesh_model_offsets(model, groups):
    """Find the smallest per-axis mesh recentering that fits native cube bounds."""
    grouped = elements_by_bone(model, groups)
    result = {name: [0.0, 0.0, 0.0] for name in groups}
    for name, elements in grouped.items():
        if not elements:
            continue
        pivot = groups[name]["origin"]
        points = []
        for element in elements:
            for corner in (element["from"], element["to"]):
                local = vsub(corner, pivot)
                points.append([-local[0], local[1], -local[2]])
        minimum = [min(point[i] for point in points) for i in range(3)]
        maximum = [max(point[i] for point in points) for i in range(3)]
        target_offset = [0.0, 0.0, 0.0]
        for axis in range(3):
            if maximum[axis] - minimum[axis] > 48 + EPS:
                raise ValueError(f"mesh for bone {name!r} exceeds native 48-pixel span on axis {axis}")
            if minimum[axis] < -24:
                target_offset[axis] = minimum[axis] + 24
            elif maximum[axis] > 24:
                target_offset[axis] = maximum[axis] - 24
        # Store offsets in the authored Blockbench bone frame. Mesh geometry is
        # reflected around Y when converted to Minecraft model coordinates.
        result[name] = [-target_offset[0], target_offset[1], -target_offset[2]]
    return result


def minecraft_cube(element, bone, texture_sizes, model_offset):
    """Convert one Blockbench cube into native Minecraft model coordinates."""
    pivot = bone["origin"]
    start, end = element["from"], element["to"]
    local_from, local_to = vsub(start, pivot), vsub(end, pivot)
    result = {
        "from": round_vec([8 - local_to[0] + model_offset[0],
                           8 + local_from[1] - model_offset[1],
                           8 - local_to[2] + model_offset[2]]),
        "to": round_vec([8 - local_from[0] + model_offset[0],
                         8 + local_to[1] - model_offset[1],
                         8 - local_from[2] + model_offset[2]]),
        "faces": {},
        "source_element_uuid": element["uuid"],
    }
    rotation = element.get("rotation") or [0, 0, 0]
    axes = [(axis, angle) for axis, angle in zip("xyz", rotation) if abs(angle) > EPS]
    if axes:
        if len(axes) != 1:
            raise ValueError(f"cube {element.get('name')!r} has unsupported multi-axis rotation {rotation}")
        axis, angle = axes[0]
        if axis not in ("x", "z"):
            raise ValueError(f"cube {element.get('name')!r} rotation axis {axis!r} is unsupported")
        origin = vsub(element["origin"], pivot)
        result["rotation"] = {
            "origin": round_vec([8 - origin[0] + model_offset[0],
                                 8 + origin[1] - model_offset[1],
                                 8 - origin[2] + model_offset[2]]),
            "axis": axis,
            # The geometry basis reflects X and Z (a 180-degree Y turn),
            # so conjugating either single-axis rotation reverses its angle.
            "angle": round(-angle, 6),
        }
    if element.get("shade") is False:
        result["shade"] = False
    face_map = {"north": "south", "south": "north", "east": "west", "west": "east",
                "up": "up", "down": "down"}
    for source_face, face in element.get("faces", {}).items():
        texture_id = face.get("texture")
        if texture_id is None:
            continue
        if not isinstance(texture_id, int) or texture_id not in texture_sizes:
            raise ValueError(f"cube {element.get('name')!r} has unknown texture id {texture_id!r}")
        width, height = texture_sizes[texture_id]
        uv = face["uv"]
        converted = [round(uv[0] * 16 / width, 6), round(uv[1] * 16 / height, 6),
                     round(uv[2] * 16 / width, 6), round(uv[3] * 16 / height, 6)]
        output_face = {"uv": converted, "texture": "#skin"}
        face_rotation = (int(face.get("rotation", 0)) + (180 if source_face in ("up", "down") else 0)) % 360
        if face_rotation:
            output_face["rotation"] = face_rotation
        result["faces"][face_map[source_face]] = output_face
    return result


def write_models(model, output_dir):
    groups, _ = get_rig(model)
    grouped_elements = elements_by_bone(model, groups)
    model_offsets = mesh_model_offsets(model, groups)
    texture_sizes = {index: (texture["width"], texture["height"])
                     for index, texture in enumerate(model.get("textures", []))}
    group_order = ordered_bones(model, groups)
    group_index = {name: index for index, name in enumerate(group_order)}
    templates_dir = ROOT / "src/main/resources/assets/govnoshevanie2/models/item"
    generated = {}

    def add_model(output_name, template_name, bone_name, cubes):
        template_path = templates_dir / f"{template_name}.json"
        try:
            document = json.loads(template_path.read_text(encoding="utf-8"))
        except OSError as exc:
            raise ValueError(f"missing model template {template_path}") from exc
        bone = groups[bone_name]
        # The legacy player katana uses texture slot 2; authored rig meshes
        # uniformly address skin. Keep the rig/echo aliases bound explicitly.
        if bone_name == "katana":
            document["textures"]["skin"] = document["textures"]["2"]
        document["source_bone"] = {"name": bone_name, "index": group_index[bone_name],
                                   "uuid": bone["uuid"]}
        if any(abs(value) > EPS for value in model_offsets[bone_name]):
            document["source_bone"]["modelOffset"] = round_vec(model_offsets[bone_name])
        document["elements"] = [minecraft_cube(cube, bone, texture_sizes,
                                               model_offsets[bone_name]) for cube in cubes]
        generated[output_name] = document

    for bone_name in group_order:
        if bone_name in ("root", "eyes_emissive", "katana"):
            continue
        cubes = grouped_elements[bone_name]
        if not cubes:
            continue
        for echo in (False, True):
            prefix = "ronin_enderman_echo_" if echo else "ronin_enderman_"
            add_model(prefix + bone_name, prefix + bone_name, bone_name, cubes)

    add_model("ronin_enderman_eyes", "ronin_enderman_eyes", "eyes_emissive",
              grouped_elements["eyes_emissive"])
    for echo, output_name, template_name in (
            (False, "ronin_katana", "ronin_katana"),
            (True, "ronin_katana_echo", "ronin_katana_echo")):
        add_model(output_name, template_name, "katana", grouped_elements["katana"])

    output_dir.mkdir(parents=True, exist_ok=True)
    summaries = []
    for name, document in generated.items():
        (output_dir / f"{name}.json").write_text(
            json.dumps(document, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        elements = document["elements"]
        bounds = [[min(e["from"][i] for e in elements), max(e["to"][i] for e in elements)]
                  for i in range(3)]
        summaries.append((name, len(elements), bounds))
    return summaries


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path, nargs="?", help="world-space pose JSON")
    parser.add_argument("--model", type=Path, default=DEFAULT_MODEL,
                        help="Blockbench source project (default: docs/models/ronin.bbmodel)")
    parser.add_argument("--output", type=Path,
                        help="destination .bbmodel (default: overwrite --model)")
    parser.add_argument("--runtime-output", type=Path,
                        help="write compact runtime rig and authored animations as JSON")
    parser.add_argument("--models-output", type=Path,
                        help="write vanilla item models for the complete authored mesh into this directory")
    args = parser.parse_args()
    model_path = args.model.resolve()
    if not args.runtime_output and not args.models_output and args.input is None:
        parser.error("input is required unless a generated output mode is specified")
    if (args.runtime_output or args.models_output) and args.output:
        parser.error("--output cannot be combined with generated output modes")
    output_path = (args.output or args.model).resolve()
    try:
        source = model_path.read_bytes()
        model = json.loads(source)
        if args.runtime_output:
            output_path = args.runtime_output.resolve()
            converted = runtime_model(model)
            converted["source_sha256"] = hashlib.sha256(source).hexdigest()
            output_path.parent.mkdir(parents=True, exist_ok=True)
            output_path.write_text(json.dumps(converted, ensure_ascii=False, indent=2) + "\n",
                                   encoding="utf-8")
            print(f"Wrote {output_path}")
        if args.models_output:
            output_dir = args.models_output.resolve()
            model_summaries = write_models(model, output_dir)
            print(f"Wrote {len(model_summaries)} models to {output_dir}")
            for name, count, bounds in model_summaries:
                print(f"{name}: {count} cubes; bounds x={bounds[0]} y={bounds[1]} z={bounds[2]}")
        if args.runtime_output or args.models_output:
            return 0
        output_path = (args.output or args.model).resolve()
        pose_data = json.loads(args.input.read_text(encoding="utf-8"))
        # Blockbench expects every cube face to exist, including deliberately
        # untextured interior faces. Keep these faces non-rendering with a null
        # texture and degenerate UVs; leave every existing face untouched.
        for element in model.get("elements", []):
            if element.get("type", "cube") != "cube":
                continue
            faces = element.setdefault("faces", {})
            for face in FACE_NAMES:
                faces.setdefault(face, {"uv": [0, 0, 0, 0], "texture": None})
        global _model_animations
        _model_animations = model.get("animations", [])
        groups, parents = get_rig(model)
        rest = rest_world(groups, parents)
        clips = normalize_input(pose_data, groups)
        summaries = []
        animations = {a["name"]: a for a in model["animations"]}
        for name, track in clips.items():
            frames, keys, pos_error, rot_error = export_clip(
                animations[name], track, groups, parents, rest)
            summaries.append((name, frames, keys, pos_error, math.degrees(rot_error)))
        output_path.parent.mkdir(parents=True, exist_ok=True)
        output_path.write_text(json.dumps(model, ensure_ascii=False, indent=2) + "\n",
                               encoding="utf-8")
    except (OSError, json.JSONDecodeError, KeyError, TypeError, ValueError) as exc:
        print(f"export failed: {exc}", file=sys.stderr)
        return 2
    print(f"Wrote {output_path}")
    for name, frames, keys, pos_error, rot_degrees in summaries:
        print(f"{name}: {frames} samples, {keys} keys; "
              f"FK max error {pos_error:.6g} model units, {rot_degrees:.6g} degrees")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
