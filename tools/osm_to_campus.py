"""Convert a small, locally held OSM XML extract into the RoadLens GeoJSON subset."""
import argparse
import json
import xml.etree.ElementTree as ET
from pathlib import Path
from collections import Counter


def tags(node):
    return {t.get("k"): t.get("v") for t in node.findall("tag")}


def convert(path):
    path = Path(path)
    if path.stat().st_size > 24*1024*1024:
        raise ValueError("请导出小于 24 MB 的局部 OSM XML")
    raw = path.read_bytes()
    if b"<!DOCTYPE" in raw.upper() or b"<!ENTITY" in raw.upper() or b"\x00" in raw:
        raise ValueError("仅支持无 DTD 的 UTF-8 XML")
    root = ET.fromstring(raw.decode("utf-8-sig"))
    if root.tag != "osm":
        raise ValueError("需要 .osm XML 文件")
    stats, points, features = Counter(), {}, []
    protected = set()
    for rel in root.findall("relation"):
        t = tags(rel)
        if t.get("type") == "multipolygon" and t.get("building"):
            stats["skipped_building_relations"] += 1
            protected.update(m.get("ref") for m in rel.findall("member") if m.get("type") == "way")

    def feature(uid, kind, points, props):
        stats[kind] += 1
        features.append({"type": "Feature", "id": uid, "properties": props,
                         "geometry": {"type": kind, "coordinates": points}})

    for node in root.findall("node"):
        uid = node.attrib["id"]
        pos = points[uid] = [float(node.attrib["lon"]), float(node.attrib["lat"])]
        t = tags(node)
        if t.get("highway") == "street_lamp" or t.get("amenity") == "bench":
            key = "lamp" if t.get("highway") == "street_lamp" else "bench"
            feature("n"+uid, "Point", pos, {"prototype": key})
    for way in root.findall("way"):
        t, uid = tags(way), way.attrib["id"]
        ns = [n.get("ref") for n in way.findall("nd")]
        if len(ns)<2 or not all(n in points for n in ns):
            stats["missing_nodes"] += 1
            continue
        coords = [points[n] for n in ns]
        props = {k: t[k] for k in ["name", "height", "building:levels", "width", "highway", "foot", "access"] if k in t}
        if t.get("building", "no") != "no":
            if uid in protected or len(ns)<4 or ns[0] != ns[-1]:
                stats["skipped_complex_buildings"] += 1
                continue
            feature("w"+uid, "Polygon", [coords], props)
        elif t.get("highway"):
            road = t["highway"]
            if (road not in ("footway", "pedestrian", "path", "living_street", "steps")
                    and t.get("foot") not in ("yes", "designated", "permissive")) \
                    or t.get("foot") in ("no", "private", "use_sidepath") or t.get("access") in ("no", "private", "customers") \
                    or t.get("area") == "yes" or t.get("oneway:foot") in ("yes", "1", "-1"):
                stats["skipped_ways"] += 1
                continue
            feature("w"+uid, "LineString", coords, props)
    if not (stats["LineString"] or stats["Polygon"]):
        raise ValueError("没有可用的简单建筑或步行线")
    result = {"type": "FeatureCollection", "attribution": "© OpenStreetMap contributors, ODbL https://www.openstreetmap.org/copyright",
              "features": features}
    return result, stats


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    geojson, report = convert(args.input)
    blob = json.dumps(geojson, ensure_ascii=False, allow_nan=False).encode()
    if len(blob) > 4*1024*1024:
        raise SystemExit("转换后超出 4 MB，请分区")
    with args.output.open("xb") as file:
        file.write(blob)
    print(dict(report))
    print("请在导入前复核通行限制、路口、轮廓和坐标。保留并展示地图来源。")
