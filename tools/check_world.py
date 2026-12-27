"""Read-only consistency check for a RoadLens world ZIP. Python 3.9+, no dependencies."""
import argparse
import csv
import io
import json
import math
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
        fence = None
        if "fence.geojson" in names:
            fence = json.loads(z.read("fence.geojson"))
            props = fence["properties"]
            geom = fence["geometry"]
            require(geom["type"] == "Polygon" and props["role"] == "capture_boundary", "boundary feature")
            ring, = geom["coordinates"]
            require(4 <= len(ring) <= 129 and ring[0] == ring[-1], "boundary closure")
            require(all(-180 <= x <= 180 and -85 <= y <= 85 for x, y in ring), "boundary coordinates")
            factor = 6371008.8 * math.pi / 180
            xy = [((x-ring[0][0])*factor*math.cos(math.radians(ring[0][1])),
                   (y-ring[0][1])*factor) for x, y in ring]
            area = abs(sum(a*d-b*c for (a, b), (c, d) in zip(xy, xy[1:]))) / 2
            length = sum(math.dist(a, b) for a, b in zip(xy, xy[1:]))
            require(math.isclose(area, props["areaM2"], abs_tol=0.01), "boundary area")
            require(math.isclose(length, props["perimeterM"], abs_tol=0.01), "boundary perimeter")
        states = {"IN", "OUT", "EDGE", "UNKNOWN"}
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
                if fence:
                    require(row["fenceAtExport"] in states, "photo fence state")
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
        terrain = scene.get("terrain")
        elevation, terrain_faces = [], []
        if terrain:
            cols, rows = terrain["columns"], terrain["rows"]
            require(2 <= cols <= 101 and 2 <= rows <= 101, "grid size")
            require(len(terrain["meters"]) == cols * rows and min(terrain["meters"]) == terrain["datumM"], "terrain datum")
            require("SOURCES.txt" in names, "terrain provenance")
            for wall in walls:
                require(wall["topZ"] > max(wall["baseA"], wall["baseB"]), "wall above ground")
            for road in roads:
                require(all(math.isfinite(road[key]) for key in ("zA", "zB")), "road elevation")
        vertices = {}
        faces = {}
        name = ""
        v_count = uv_count = 0
        for line in obj:
            fields = line.split()
            if not fields:
                continue
            if fields[0] == "o":
                name = fields[1]
            elif fields[0] == "v":
                v_count += 1
                xyz = tuple(map(float, fields[1:]))
                require(len(xyz) == 3 and all(map(math.isfinite, xyz)), "invalid vertex")
                if name == "terrain":
                    elevation.append(xyz)
                else:
                    vertices.setdefault(name, []).append(xyz)
            elif fields[0] == "vt":
                uv_count += 1
            elif fields[0] == "usemtl":
                material = fields[1]
                require(material in materials, "material " + material)
            elif fields[0] == "f":
                require(len(fields) >= 4 and (name == "terrain" or name not in faces), "face " + name)
                for token in fields[1:]:
                    refs = token.split("/")
                    i = int(refs[0])
                    require(i != 0 and -v_count <= i <= v_count, "vertex " + token)
                    if materials[material]:
                        require(len(refs) > 1 and 0 < int(refs[1]) <= uv_count, "texture UV " + token)
                if name == "terrain":
                    require(terrain is not None and material == "terrain", "grid material")
                    terrain_faces.append(tuple(map(int, fields[1:])))
                else:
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
        itinerary = json.loads(z.read("itinerary.json"))
        if fence:
            require(itinerary["fenceRestricted"] == props["restrictRoute"], "route fence switch")
        if terrain:
            n = cols * rows
            require(len(elevation) == n, "terrain vertices")
            x, y = terrain["xy0"]
            dx, dy = terrain["spacingXY"]
            for k, v in enumerate(elevation):
                expected = (x + k % cols * dx, y + k // cols * dy, terrain["meters"][k] - terrain["datumM"])
                require(math.dist(v, expected) < 1e-5, "terrain vertex")
            def ground(px, py):
                u = min(cols - 1, max(0, (px - x) / dx))
                v = min(rows - 1, max(0, (py - y) / dy))
                i, j = min(cols - 2, int(u)), min(rows - 2, int(v))
                k = j * cols + i
                u, v = u - i, v - j
                return (1 - max(u, v)) * elevation[k][2] + min(u, v) * elevation[k+cols+1][2] + (
                    (u-v)*elevation[k+1][2] if u > v else (v-u)*elevation[k+cols][2])
            tops = {}
            for index, wall in enumerate(walls, 1):
                a, b, top_b, top_a = vertices[f"wall_{index}"]
                roof = wall["topZ"]
                require(abs(tops.setdefault(wall["building"], roof) - roof) < 1e-5, "level roof")
                for point, key, base, top in ((a, "a", "baseA", top_a), (b, "b", "baseB", top_b)):
                    require(math.dist(point, (*wall[key], wall[base])) < 1e-5, "wall base")
                    require(abs(point[2] - ground(*point[:2])) < 1e-5, "wall contact")
                    require(math.dist(top, (*wall[key], roof)) < 1e-5, "wall top")
            for index, road in enumerate(roads, 1):
                for key, z_key in (("a", "zA"), ("b", "zB")):
                    require(abs(ground(*road[key]) - road[z_key]) < 1e-5, "road centre")
                strip = vertices[f"road_{index}"]
                require(len(strip) == 4 and all(abs(h-ground(px,py)-0.08) < 1e-5 for px,py,h in strip), "road contact")
            for photo in photos.values():
                pose = photo["projection"]["pose"]
                if "position" in pose:
                    east, north, up = pose["position"]
                    require(abs(up-ground(east, north)-1.55) < 1e-5, "camera height")
            cells = (j * cols + i - n for j in range(rows - 1) for i in range(cols - 1))
            require(terrain_faces == [face for a in cells for face in (
                (a, a+1, a+cols+1), (a, a+cols+1, a+cols))], "terrain faces")
        steps = itinerary["steps"]
        require(all(s["edge"] in by_id for s in steps), "route")
        with z.open("trajectory.csv") as stream:
            fixes = 0
            for row in csv.DictReader(io.TextIOWrapper(stream, encoding="utf-8")):
                if terrain:
                    height = ground(float(row["east_m"]), float(row["north_m"]))
                    require(abs(float(row["ground_z_m"]) - height) < 1e-5, "track ground")
                    require(abs(float(row["camera_z_m"]) - height - 1.55) < 1e-5, "track camera")
                if fence:
                    require(row["fence_at_export"] in states, "GPS fence state")
                fixes += 1
        return dict(terrain_faces=len(terrain_faces), boundary=bool(fence), buildings=len(buildings), walls=len(walls), areas=len(areas), roads=len(roads),
                    steps=len(steps), photos=len(photos), positions=fixes, faces=len(faces),
                    textures=sum(bool(t) for t in faces.values()))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    print(json.dumps(check(parser.parse_args().archive)))
