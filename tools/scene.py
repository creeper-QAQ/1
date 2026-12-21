"""RoadLens offline scene builder. East, up, south in metres. No network access."""
import hashlib
import io
import json
import math
import os
from pathlib import Path
import struct
import time
import uuid

import numpy as np
from PIL import Image, ImageDraw, ImageOps


def read(file):
    return json.loads(Path(file).read_text(encoding="utf-8-sig"))


def write(file, obj):
    temp = file.with_suffix(".new")
    temp.write_text(json.dumps(obj, ensure_ascii=False, indent=2), encoding="utf-8")
    os.replace(temp, file)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def encode(obj):
    return json.dumps(obj, sort_keys=True, ensure_ascii=False, allow_nan=False).encode()


def within(root, name):
    target = (root / name).resolve()
    if not target.is_relative_to(root.resolve()):
        raise ValueError("引用超出项目目录")
    return target


def rectify(image, points, width, height, masks=()):
    """Inverse homography in pixel coordinates. TL, TR, BR, BL as seen from outside."""
    p = np.asarray(points, dtype=float)
    if p.shape != (4, 2) or not np.isfinite(p).all() or (p < 0).any() or (p > 1).any():
        raise ValueError("请在原图内依次点左上、右上、右下、左下")
    p *= np.array(image.size)
    d = np.roll(p, -1, 0) - p
    if np.any(d[:, 0]*np.roll(d[:, 1], -1) - d[:, 1]*np.roll(d[:, 0], -1) < 25):
        raise ValueError("四角过近、凹陷或顺序有误")
    m = []
    for (u, v), (x, y) in zip([(0, 0), (width, 0), (width, height), (0, height)], p):
        m += [[u, v, 1, 0, 0, 0, -u*x, -v*x], [0, 0, 0, u, v, 1, -u*y, -v*y]]
    coeff = np.linalg.solve(m, p.ravel())
    image = image.convert("RGB")
    draw = ImageDraw.Draw(image)
    for a, b in masks:
        x, y = np.sort(np.array([a, b])*image.size, axis=0)
        draw.rectangle([tuple(x), tuple(y)], fill=(78, 84, 83))
    return image.transform((width, height), Image.Transform.PERSPECTIVE, coeff,
                           resample=Image.Resampling.BICUBIC)


def tile(image):
    """Feather only borders towards a common sample. Matching borders don't imply invisible seams."""
    arr = np.asarray(image, dtype=np.float32).copy()
    for a in [arr, arr.transpose(1, 0, 2)]:
        n = max(1, len(a)//9)
        edge = (a[0]+a[-1])*.5
        for k in range(n):
            f = .5-.5*math.cos(math.pi*k/n)
            for i in [k, -1-k]:
                a[i] = f*a[i]+(1-f)*edge
    return Image.fromarray(np.uint8(arr.clip(0, 255)))


def roof_indices(ring):
    """Ear clipping for simple, concave footprints. Skip malformed roofs."""
    ring = np.asarray(ring, dtype=float)
    ids = list(range(len(ring)))
    def side(a, b, c):
        u, v = ring[b]-ring[a], ring[c]-ring[a]
        return u[0]*v[1]-u[1]*v[0]
    if sum(side(0, i-1, i) for i in ids[2:]) < 0:
        ids.reverse()
    triangles = []
    while len(ids) > 2:
        for i, b in enumerate(ids):
            a, c = ids[i-1], ids[(i+1) % len(ids)]
            if abs(side(a, b, c)) < 1e-7:
                ids.pop(i)
                break
            if side(a, b, c) < 0:
                continue
            if any(min(side(a, b, j), side(b, c, j), side(c, a, j)) >= -1e-7
                   for j in ids if j not in (a, b, c)):
                continue
            triangles += [a, b, c]
            ids.pop(i)
            break
        else:
            return []
    return triangles


class GLB:
    def __init__(self):
        self.doc = {"asset": {"version": "2.0", "generator": "RoadLens Survey Studio"},
                    "scene": 0, "scenes": [{"nodes": []}], "nodes": [], "meshes": [],
                    "materials": [], "bufferViews": [], "accessors": []}
        self.bin = bytearray()
        self.materials = {}

    def block(self, raw):
        self.bin += b"\0" * (-len(self.bin) % 4)
        views = self.doc["bufferViews"]
        views.append({"buffer": 0, "byteOffset": len(self.bin), "byteLength": len(raw)})
        self.bin += raw
        return len(views)-1

    def attr(self, vals):
        v = np.array(vals, dtype="<f4")
        if not np.isfinite(v).all():
            raise ValueError("坐标非有限实数")
        a = self.doc["accessors"]
        a.append({"bufferView": self.block(v.tobytes()), "componentType": 5126, "count": len(v),
                  "type": "VEC"+str(v.shape[1]), "min": v.min(axis=0).tolist(), "max": v.max(axis=0).tolist()})
        return len(a)-1

    def material(self, color, image=None):
        key = str(image) if image else color
        if key in self.materials:
            return self.materials[key]
        props = {"metallicFactor": 0, "roughnessFactor": 1}
        if image:
            images = self.doc.setdefault("images", [])
            textures = self.doc.setdefault("textures", [])
            images.append({"bufferView": self.block(image.read_bytes()), "mimeType": "image/png"})
            textures.append({"source": len(images)-1})
            props["baseColorTexture"] = {"index": len(textures)-1}
        else:
            props["baseColorFactor"] = list(color)+[1]
        mats = self.doc["materials"]
        mats.append({"pbrMetallicRoughness": props, "doubleSided": True})
        self.materials[key] = len(mats)-1
        return len(mats)-1

    def mesh(self, name, pts, mat, uv=None):
        attrs = {"POSITION": self.attr(pts)}
        if uv is not None:
            attrs["TEXCOORD_0"] = self.attr(uv)
        meshes = self.doc["meshes"]
        meshes.append({"name": name, "primitives": [{"attributes": attrs, "material": mat}]})
        return len(meshes)-1

    def put(self, name, mesh, origin=(0, 0, 0), yaw=0, scale=1, source="map"):
        a = -math.radians(yaw)*.5
        self.doc["scenes"][0]["nodes"].append(len(self.doc["nodes"]))
        self.doc["nodes"].append({"name": name, "mesh": mesh, "translation": list(origin),
                                  "rotation": [0, math.sin(a), 0, math.cos(a)], "scale": [scale]*3,
                                  "extras": {"source": source}})

    def quad(self, name, pts, mat, u=1, v=1, source="map", textured=False):
        idx = [0, 3, 2, 0, 2, 1]
        uv = [(0, 0), (u, 0), (u, v), (0, v)]
        self.put(name, self.mesh(name, [pts[i] for i in idx], mat,
                                 [uv[i] for i in idx] if textured else None), source=source)

    def save(self, file):
        self.doc["buffers"] = [{"byteLength": len(self.bin)}]
        doc = encode(self.doc)
        doc += b" " * (-len(doc) % 4)
        self.bin += b"\0" * (-len(self.bin) % 4)
        with file.open("wb") as f:
            f.write(struct.pack("<4sII", b"glTF", 2, 28+len(doc)+len(self.bin)))
            f.write(struct.pack("<I4s", len(doc), b"JSON")+doc)
            f.write(struct.pack("<I4s", len(self.bin), b"BIN\0"))
            f.write(self.bin)


def box(center, size):
    x, y, z = np.array(size)*.5
    points = [(i*x, j*y, k*z) for i in (-1, 1) for j in (-1, 1) for k in (-1, 1)]
    result = []
    for face in [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)]:
        for i in [0, 1, 2, 0, 2, 3]:
            result.append((np.array(points[face[i]])+center).tolist())
    return result


def assemble(scene, tiles, root, file, enhanced=False):
    g = GLB()
    groups, prototypes, unknown = {}, {}, []
    for wall in scene["walls"]:
        name, h = wall["id"], wall["height"]
        a, b = wall["a"], wall["b"]
        groups.setdefault(wall["building"], []).append(wall)
        if not wall["ccw"]:
            a, b = b, a
        binding = tiles.get(name, {})
        mod = enhanced and binding.get("edited")
        rel = binding.get("edited") if mod else binding.get("texture")
        mat = g.material((.55, .54, .49), within(root, rel) if rel else None)
        pts = [[a[0], h, -a[1]], [b[0], h, -b[1]], [b[0], 0, -b[1]], [a[0], 0, -a[1]]]
        src = binding.get("editSource") if mod else "photo_rectified" if rel else "placeholder"
        g.quad(name, pts, mat, source=src, textured=bool(rel))
        # Optional manual entrance in normalized wall coordinates, with real depth.
        if enhanced and binding.get("door"):
            x, width, height, depth = binding["door"]
            length = math.dist(a, b)
            if not (0 < width <= length and 0 < height <= h and 0 < depth <= 5 and width/2 <= x*length <= length-width/2):
                raise ValueError("入口超出立面 "+name)
            normal = math.radians(wall["outward"])
            origin = [a[0]+(b[0]-a[0])*x+math.sin(normal)*depth*.5, height/2,
                      -a[1]-(b[1]-a[1])*x-math.cos(normal)*depth*.5]
            door = g.mesh(name+" entrance", box([0, 0, 0], [width, height, depth]), g.material((.15, .21, .23)))
            g.put(name+" entrance", door, origin, wall["outward"], source="manual_proxy")
    for key, sides in groups.items():
        ring = [s["a"] for s in sides]
        ids = roof_indices(ring)
        if not ids:
            unknown.append("屋顶轮廓异常 "+key)
            continue
        tri = [[ring[i][0], sides[0]["height"], -ring[i][1]] for i in ids]
        g.put(key+" roof", g.mesh(key+" roof", tri, g.material((.23, .25, .24))), source="flat_roof_inferred")
    for e in scene["roads"]:
        info = tiles.get("paving", {})
        rel = info.get("edited") if enhanced and info.get("edited") else info.get("texture")
        mat = g.material((.22, .24, .24), within(root, rel) if rel else None)
        a, b = np.array(e["a"]), np.array(e["b"])
        length = math.dist(a, b)
        n = np.array([a[1]-b[1], b[0]-a[0]])*e["width"]/(2*length)
        pts = [[float(x), .015, -float(y)] for x, y in (b+n, b-n, a-n, a+n)]
        size = info.get("metres", [1, 1])
        g.quad(e["id"], pts, mat, e["width"]/size[0], length/size[1],
               (info.get("editSource") if enhanced and info.get("edited") else "tiled_photo") if rel else "map_proxy", bool(rel))
    for a in scene["assets"]:
        key = a["prototype"]
        if key not in prototypes:
            if key.startswith("lamp"):
                pts = box([0, 2.5, 0], [.14, 5, .14])+box([0, 5, -.52], [.33, .19, 1.22])
            elif key.startswith("bench"):
                pts = box([0, .45, 0], [1.6, .1, .5])+box([0, .72, .2], [1.6, .6, .1])
                for x in [-.57, .57]:
                    pts += box([x, .2, 0], [.1, .4, .4])
            elif key.startswith("railing"):
                pts = box([0, 1, 0], [2, .08, .08])
                for x in [-.94, .94]:
                    pts += box([x, .5, 0], [.08, 1, .08])
            else:
                unknown.append("无原型 "+key)
                continue
            prototypes[key] = g.mesh(key, pts, g.material((.13, .18, .19)))
        g.put(a["id"], prototypes[key], [a["xy"][0], 0, -a["xy"][1]], a["yaw"], a["scale"], "map_instance_procedural_proxy")
    g.save(file)
    return {"nodes": len(g.doc["nodes"]), "meshes": len(g.doc["meshes"]), "prototypes": prototypes, "warnings": unknown}


class Project:
    def __init__(self, source, workspace=None):
        self.source = Path(source).resolve()
        paths = list(self.source.glob("roads/*/scene.json"))
        if len(paths) != 1:
            raise ValueError("请选择一次导出的根目录，需包含一份 roads/…/scene.json。无底图且无有效轨迹时无法装配")
        self.scene = read(paths[0])
        self.faces = {w["id"]: w for w in self.scene["walls"]}
        self.id = str(read(self.source/"project.json")["id"])
        key = digest(self.id.encode())[:16]
        self.root = Path(workspace) if workspace else Path.home()/"RoadLensStudio"/key
        self.root.mkdir(exist_ok=True, parents=True)
        self.tex = self.root/"textures"
        self.tex.mkdir(exist_ok=True)
        self.version = digest(encode([self.id, self.scene["originLonLat"], self.scene["walls"]]))
        self.index = self.root/"bindings.json"
        rec = read(self.index) if self.index.exists() else {"base": self.version, "bindings": {}}
        if self.version != rec["base"]:
            raise ValueError("项目或建筑底图发生变化。请使用另一个工作目录并重新核对立面")
        self.tiles = rec["bindings"]
        self.items, self.raw, self.skips = {}, [], []
        self.stats = {"samples": 0, "decodedAttempts": 0, "duplicates": 0, "rejected": 0}
        for path in sorted(self.source.glob("roads/*/sessions/*/references/index.json")):
            index = read(path)
            for k in self.stats:
                self.stats[k] += index.get(k, 0)
            for frame in index["frames"]:
                self.raw.append(frame)
                if frame["state"] != "confirmed":
                    continue
                photo = within(path.parent, frame["file"])
                if not photo.is_file():
                    self.skips.append(str(photo.name))
                    continue
                self.items[path.parents[1].name+"/"+photo.name] = (frame, photo)

    def save(self):
        write(self.index, {"base": self.version, "bindings": self.tiles})

    def texture(self, uid, points, size=(1, 1), masks=(), door=None):
        frame, path = self.items[uid]
        key = frame["face"] if frame["kind"] == "facade" else frame["kind"]
        if frame["kind"] == "facade" and key in self.faces:
            w = self.faces[key]
            size = [math.dist(w["a"], w["b"]), w["height"]]
        elif key != "paving":
            raise ValueError("仅处理已确认的立面或路面。设施参考图留给建模使用")
        if len(size) != 2 or any(not .01 <= x <= 3000 for x in size):
            raise ValueError("请输入采样宽、高的米数")
        dims = [max(16, round(1536*x/max(size))) for x in size]
        selection = {"id": uid, "key": key, "sha256": digest(path.read_bytes()), "corners": points, "masks": masks,
                     "metres": list(size), "version": 1}
        tile_id = digest(encode(selection))
        dest = self.tex/(tile_id+".png")
        if not dest.is_file():
            with Image.open(path) as src:
                rect = rectify(ImageOps.exif_transpose(src), points, *dims, masks)
            if key == "paving":
                rect = tile(rect)
            temp = dest.with_suffix(".tmp")
            rect.save(temp, format="PNG")
            os.replace(temp, dest)
        old = self.tiles.get(key, {})
        if old.get("texture") == "textures/"+dest.name:
            selection = dict(old)
        selection.update({"texture": "textures/"+dest.name, "source": "photo_rectified", "door": door})
        self.tiles[key] = selection
        self.save()
        return dest

    def edit(self, uid, path, source):
        frame = self.items[uid][0]
        key = frame["face"] if frame["kind"] == "facade" else frame["kind"]
        b = self.tiles.get(key)
        if not b or uid != b["id"] or source not in ("ai_assisted", "manual_edit"):
            raise ValueError("先从这张已确认照片制作实拍版本，再选对应的修订图")
        with Image.open(within(self.root, b["texture"])) as ref, Image.open(path) as img:
            if img.size != ref.size:
                raise ValueError("修订图尺寸应保持 "+str(ref.size))
            out = io.BytesIO()
            img.convert("RGB").save(out, format="PNG")
            raw = out.getvalue()
        dest = self.tex/(digest(raw)+".png")
        if not dest.exists():
            dest.write_bytes(raw)
        b.update({"edited": "textures/"+dest.name, "editSource": source})
        self.save()

    def metrics(self):
        accepted = [r for r in self.raw if r["state"] == "confirmed" and r["kind"] == "facade" and r["face"] in self.faces]
        guessed = [r for r in accepted if r.get("candidate")]
        hits = sum(r["candidate"] == r["face"] for r in guessed)
        return dict(self.stats, stored=len(self.raw), pending=sum(x["state"] == "pending" for x in self.raw),
                    reviewed_facade=len(accepted), compared=len(guessed), agree=hits, abstained=len(accepted)-len(guessed),
                    agreement=hits/len(guessed) if guessed else None,
                    abstention=(1-len(guessed)/len(accepted)) if accepted else None,
                    missing_jpg=self.skips, note="仅在人工确认立面的子集比较，含选择偏差。未给全量准确率")

    def build(self):
        start = time.perf_counter()
        rev = self.root/(time.strftime("%Y%m%d-%H%M%S")+"-"+uuid.uuid4().hex[:6])
        rev.mkdir()
        # Directed change list. Never silently swap to a new photo or generated surface.
        last = self.root/"latest.json"
        prev = read(last) if last.exists() else {}
        keys = {k: digest(encode(v)) for k, v in self.tiles.items()}
        changed = sorted(k for k in keys.keys() | prev.keys() if keys.get(k) != prev.get(k))
        summary = dict(projectId=self.id, revision=rev.name, originLonLat=self.scene["originLonLat"],
                       source=self.version, changed=changed, metrics=self.metrics(), bindings=self.tiles,
                       noPhoto=sorted(self.faces.keys()-self.tiles.keys()),
                       manualOrAI=[key for key, data in self.tiles.items() if data.get("edited")],
                       instances=self.scene["assets"], materialNote="仅基本色，未测量 PBR。尺寸见 bindings，楼高与道路宽度可能为估算")
        assemble(self.scene, {}, self.root, rev/"A-map.glb")
        summary["B"] = assemble(self.scene, self.tiles, self.root, rev/"B-photo.glb")
        if any(val.get("door") or val.get("edited") for val in self.tiles.values()):
            summary["C"] = assemble(self.scene, self.tiles, self.root, rev/"C-reviewed.glb", True)
        prototypes = {}
        for uid, (frame, _) in self.items.items():
            prototypes.setdefault(frame.get("prototype") or frame["kind"], []).append(uid)
        summary["referenceGroups"] = prototypes
        summary["seconds"] = round(time.perf_counter()-start, 3)
        summary["sizes"] = {p.name: p.stat().st_size for p in rev.glob("*.glb")}
        write(rev/"audit.json", summary)
        write(rev/"scene.json", self.scene)
        write(last, keys)
        self.save()
        return rev, summary
