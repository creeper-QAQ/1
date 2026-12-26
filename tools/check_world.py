"""Read-only consistency check for a RoadLens world ZIP. Python 3.9+, no dependencies."""
import argparse
import csv
import io
import json
from pathlib import Path
from zipfile import ZipFile


def require(condition, label):
    if not condition:
        raise ValueError(label)


def check(path):
    with ZipFile(path) as z:
        names = set(z.namelist())
        require(len(names) == len(z.infolist()), "duplicate archive names")
        require(all(not n.startswith("/") and ".." not in n.split("/") and "\\" not in n for n in names),
                "unexpected path")
        require(z.testzip() is None, "CRC error")
        require({"scene.obj", "scene.mtl", "scene.json", "targets.json", "trajectory.csv",
                 "campus.geojson", "itinerary.json", "observations.jsonl", "PROMPT.md"} <= names, "missing index")
        require(not any(n.lower().endswith((".mp4", "satellite.png", "drawing.json")) for n in names),
                "private draft or movie in AI package")
        scene = json.loads(z.read("scene.json"))
        require(scene["axis"] == "east_north_up" and len(scene["originLonLat"]) == 2, "coordinate basis")
        walls, roads, areas = scene["walls"], scene["roads"], scene["areas"]
        expected = {w["id"] for w in walls + roads} | {"area/" + a["id"] for a in areas} | {"ground"}
        targets = json.loads(z.read("targets.json"))["targets"]
        by_id = {t["id"]: t for t in targets}
        require(len(targets) == len(by_id) and set(by_id) == expected, "scene / target mismatch")
        photos = {}
        with z.open("observations.jsonl") as source:
            for line in source:
                row = json.loads(line)
                key = row["frameId"]
                require(key not in photos and row["state"] != "rejected", key)
                require(row["path"] == "frames/" + key and row["path"] in names, key)
                with z.open(row["path"]) as image:
                    require(image.read(2) == b"\xff\xd8", "JPEG " + key)
                match = row["projection"]
                require(match["rayCount"] in (0, 1, 63), "ray count")
                if match["rayCount"] == 63:
                    require(len(row["cameraToENU"]) == 9 and row["focalPxEstimate"] > 0, "camera " + key)
                for hit in match["candidates"]:
                    require(hit["id"] in by_id and key in by_id[hit["id"]]["candidateFrames"], "ray " + key)
                    require(0 <= hit["wallCellMask"] < 4096, "mask " + key)
                photos[key] = row
        require({n for n in names if n.startswith("frames/")} == {p["path"] for p in photos.values()},
                "extra reference")
        for key, target in by_id.items():
            for f in target["confirmedFrames"]:
                require(photos[f]["state"] == "confirmed" and photos[f]["face"] == key, "review " + key)
            for f in target["candidateFrames"]:
                require(key in {hit["id"] for hit in photos[f]["projection"]["candidates"]}, "reverse link " + key)
            state = "confirmed" if target["confirmedFrames"] else "candidate" if target["candidateFrames"] else "unseen"
            require(target["state"] == state, "state " + key)
        materials = {}
        for line in z.read("scene.mtl").decode().splitlines():
            if line.startswith("newmtl "):
                material = line.split()[1]
                materials[material] = None
            elif line.startswith("map_Kd "):
                texture = line.split()[1]
                require(texture in names, texture)
                materials[material] = texture
        obj = z.read("scene.obj").decode().splitlines()
        require("mtllib scene.mtl" in obj, "material library")
        faces = {}
        v_count = uv_count = 0
        for line in obj:
            fields = line.split()
            if not fields:
                continue
            if fields[0] == "o":
                name = fields[1]
            elif fields[0] == "v":
                v_count += 1
            elif fields[0] == "vt":
                uv_count += 1
            elif fields[0] == "usemtl":
                material = fields[1]
                require(material in materials, "material " + material)
            elif fields[0] == "f":
                require(len(fields) >= 4 and name not in faces, "face " + name)
                for token in fields[1:]:
                    refs = token.split("/")
                    i = int(refs[0])
                    require(i != 0 and -v_count <= i <= v_count, "vertex " + token)
                    if materials[material]:
                        require(len(refs) > 1 and 0 < int(refs[1]) <= uv_count, "texture UV " + token)
                faces[name] = materials[material]
        for n, wall in enumerate(walls, 1):
            tex = faces[f"wall_{n}"]
            t = by_id[wall["id"]]
            require(bool(t["textureSource"]) == bool(tex), "wall texture")
            if tex:
                key = t["textureSource"]
                require(tex == f"textures/wall_{n}.jpg" and key in t["confirmedFrames"] and
                        len(photos[key]["wallQuadUV"]) == 8, "texture source " + key)
        buildings = {w["building"] for w in walls}
        require(len(faces) == len(walls) + len(areas) + len(roads) + 2 * len(buildings), "mesh size")
        steps = json.loads(z.read("itinerary.json"))["steps"]
        require(all(s["edge"] in by_id for s in steps), "route")
        with z.open("trajectory.csv") as stream:
            fixes = sum(1 for _ in csv.DictReader(io.TextIOWrapper(stream, encoding="utf-8")))
        return dict(buildings=len(buildings), walls=len(walls), areas=len(areas), roads=len(roads),
                    steps=len(steps), photos=len(photos), positions=fixes, faces=len(faces),
                    textures=sum(bool(t) for t in faces.values()))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    print(json.dumps(check(parser.parse_args().archive)))
