"""Build local room GLBs. Never align scans that do not share an AR anchor."""
import io
import json
import os
import sys
import time
import uuid
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter
from scene import GLB, read, write


def geometry(file):
    # RoadLens 0.3 typed binary PLY. Do not interpret arbitrary PLY declarations.
    with file.open("rb") as f:
        if f.readline() != b"ply\n" or f.readline() != b"format binary_little_endian 1.0\n":
            raise ValueError("不支持的 PLY")
        n = k = 0
        for _ in range(24):
            line = f.readline(1024).strip()
            if line.startswith(b"element vertex "):
                n = int(line.split()[-1])
            if line.startswith(b"element face "):
                k = int(line.split()[-1])
            if line == b"end_header":
                break
        else:
            raise ValueError("缺少网格头")
        if not 0<n<=180000 or not 0<k<=305000 or file.stat().st_size-f.tell()!=n*16+k*13:
            raise ValueError("网格数据长度异常")
        verts = np.fromfile(f, dtype=[("pos","<f4",3),("rgb","u1",3),("state","u1")], count=n)
        cells = np.fromfile(f, dtype=[("size","u1"),("indices","<u4",3)], count=k)
        if np.any(cells["size"]!=3) or cells["indices"].max()>=n or not np.isfinite(verts["pos"]).all():
            raise ValueError("面索引或坐标无效")
    return verts, cells["indices"].copy()


def project(vertices, data):
    """One best supported image per triangle. Depth and UV use separate transforms."""
    world = np.array(data["cameraToAnchor"], dtype=np.float32).reshape((4,4), order="F")
    clip = np.array(data["anchorToClip"], dtype=np.float32).reshape((4,4), order="F")
    camera = (vertices-world[:3, 3]) @ world[:3, :3]
    z = -camera[:, 2]
    uv = (camera[:, :2]*[data["fx"], -data["fy"]]/np.maximum(z[:,None], .01)+[data["cx"], data["cy"]])/[data["width"], data["height"]]
    h = vertices @ clip.T[:3, :] + clip[:, 3]
    screen = h[:, :2]/np.maximum(h[:, 3:4], .01)*[.5, -.5]+.5
    width, height = data["cols"], data["rows"]
    if not 2<=width<=128 or not 2<=height<=128:
        raise ValueError("深度图尺寸异常")
    grid = np.asarray(data["depthMM"], dtype=np.float32).reshape(height,width)*.001
    x, y = (screen*[width,height]).astype(np.int32).T
    depth = grid[y.clip(0,height-1), x.clip(0,width-1)]
    visible = ((z>.23)&(h[:,3]>0)&(depth>0)&(np.abs(depth-z)<(.068+.044*z))&
               (screen.min(axis=1)>=0)&(screen.max(axis=1)<1)&(uv.min(axis=1)>.008)&(uv.max(axis=1)<.992))
    return visible, uv.astype(np.float32)


def best_images(pos, triangles, images):
    best = np.zeros(len(triangles), dtype=np.float32)
    choice = np.full(len(best), -1, dtype=np.int32)
    coords = np.zeros((len(best),3,2), dtype=np.float32)
    for i, path in enumerate(images):
        data = read(path)
        valid, uv = project(pos, data)
        ids = np.nonzero(valid[triangles].all(axis=1))[0]
        if not len(ids):
            continue
        sample = uv[triangles[ids]]
        a, b = sample[:,1]-sample[:,0], sample[:,2]-sample[:,0]
        area = np.abs(a[:,0]*b[:,1]-a[:,1]*b[:,0])*data["width"]*data["height"]
        weight = area*(1.0-.72*np.max(np.abs(sample-.5),axis=(1,2)))
        good = (weight>best[ids]*1.1)&(area>2)
        selected = ids[good]
        choice[selected], best[selected], coords[selected] = i, weight[good], sample[good]
    return choice, coords


def image_material(g, photo, uvs):
    # Avoid embedding whole unneeded photos in the viewer asset. Still review before sharing.
    with Image.open(photo) as img:
        im = img.convert("RGB")
    mask = Image.new("L", im.size, 0)
    draw = ImageDraw.Draw(mask)
    for face in (uvs*im.size).astype(np.int32).reshape(-1,6):
        draw.polygon(face.tolist(), fill=255)
    padded = mask.filter(ImageFilter.MaxFilter(5))
    im = Image.composite(im, Image.new("RGB", im.size, (30,35,35)), padded)
    raw = io.BytesIO()
    im.save(raw, "JPEG", quality=93)
    pics, textures = g.doc.setdefault("images", []),g.doc.setdefault("textures", [])
    pics.append({"bufferView":g.block(raw.getvalue()), "mimeType":"image/jpeg"})
    textures.append({"source":len(pics)-1})

    material = {"doubleSided":True, "pbrMetallicRoughness":{"baseColorTexture":{"index":len(textures)-1},
                                                         "metallicFactor":0, "roughnessFactor":1}}
    g.doc["materials"].append(material)
    return len(g.doc["materials"])-1


def build(take, images, output):
    source = take/"room.ply"
    vertices, triangles = geometry(source)
    pos = vertices["pos"].copy()
    choice, coords = best_images(pos, triangles, images)
    g = GLB()
    bindings = {}
    for i in np.unique(choice):
        selected = choice==i
        pts = triangles[selected].ravel()
        if i<0:
            mesh = g.mesh("depth_color",pos[pts],g.material((1,1,1)))
            rgb = vertices["rgb"][pts].astype(np.float32)/255
            rgb = np.where(rgb<=.04045,rgb/12.92,((rgb+.055)/1.055)**2.4)
            g.doc["meshes"][mesh]["primitives"][0]["attributes"]["COLOR_0"]=g.attr(rgb)
            g.put("color",mesh,source="depth_vertex_color")
        else:
            path=images[i];uv=coords[selected].reshape(-1,2)
            mat=image_material(g,path.with_suffix(".jpg"),uv)
            mesh=g.mesh(path.stem,pos[pts],mat,uv)
            g.put(path.stem,mesh,source="projected_camera_frame")
            bindings[path.parent.parent.name+"/"+path.stem]=int(selected.sum())
    g.doc["extensionsUsed"]=["KHR_materials_unlit"]
    for mat in g.doc["materials"]:
        mat["extensions"]={"KHR_materials_unlit":{}}
    g.save(output)
    return {"take":take.name, "space":read(take/"space.json"), "triangles":len(triangles),
            "photoFaces":int((choice>=0).sum()),"colorFaces":int((choice<0).sum()), "frameFaceCounts":bindings,
            "unit":"metre", "generated":False, "coordinates":"right-handed local Y up",
            "note":"只使用实拍与观测顶点色。遮挡和接缝需复核，不代表真实表面覆盖率"}


def rooms(folder, dest=None):
    source=Path(folder).resolve()
    reports=list(source.glob("roads/*/space_report.json"))
    if not reports:
        raise ValueError("需要自由空间项目的完整导出目录")
    dest=Path(dest) if dest else source.parent/("Space-"+time.strftime("%Y%m%d-%H%M%S")+"-"+uuid.uuid4().hex[:4])
    groups={}
    for report in reports:
        for take in sorted((report.parent/"sessions").iterdir()):
            meta=take/"space.json"
            if not meta.is_file() or not read(take/"session.json").get("readable"):
                continue
            ident=read(meta)["scanId"]
            record=groups.setdefault(ident,{"src":None,"images":[]})
            record["images"].extend(p for p in sorted((take/"keyframes").glob("depth_*.json")) if p.with_suffix(".jpg").exists())
            if (take/"room.ply").exists():
                record["src"]=take
    if not any(v["src"] for v in groups.values()):
        raise ValueError("没有可用的深度网格。普通取景和仅视频导出不含三维数据")
    dest.mkdir(parents=True,exist_ok=False)
    result=[]
    for i,item in enumerate(groups.values(),start=1):
        if item["src"]:
            filename="space-%02d.glb"%i
            stats=build(item["src"],item["images"],dest/filename)
            stats["file"]=filename
            result.append(stats)
    write(dest/"space_audit.json",result)
    return dest


if __name__=="__main__":
    print(rooms(sys.argv[1]))
