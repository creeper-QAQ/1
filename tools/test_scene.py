"""Controlled geometry and image fixtures. Never loaded by the app."""
import json
import os
import struct
import tempfile
import unittest
from pathlib import Path
import numpy as np
from PIL import Image
from scene import Project, read, write, rectify, tile, roof_indices


def fixture(root):
    root = Path(root)
    road = root/"roads/r"
    refs = road/"sessions/s/references"
    refs.mkdir(parents=True)
    write(root/"project.json", {"id": "test"})
    walls = []
    ring = [(0, 0), (20, 0), (20, 10), (0, 10)]
    for i in range(4):
        walls.append(dict(id="a/F"+str(i+1), building="a", height=10, a=ring[i], b=ring[(i+1)%4], ccw=True, outward=(180-90*i)%360))
    write(road/"scene.json", dict(version=1, walls=walls, originLonLat=[0, 0],
                                 roads=[dict(id="r/1", a=(0, -4), b=(20, -4), width=3)],
                                 assets=[dict(id="L"+str(i), prototype="lamp", xy=(i*15, -2), yaw=180, scale=1) for i in range(2)]))
    frames = []
    for i, (kind, face) in enumerate([("facade", "a/F1"), ("paving", ""), ("facade", "a/F3")]):
        filename = str(i)+".jpg"
        frames.append(dict(file=filename, state="pending" if i==2 else "confirmed", kind=kind, face=face, take_ms=i*500,
                           candidate="a/F2" if i==0 else ""))
        image = Image.fromarray(np.random.default_rng(i).integers(0, 255, (90, 180, 3), dtype="u1"))
        image.save(refs/filename)
    write(refs/"index.json", dict(frames=frames, samples=25, decodedAttempts=4))


CORNERS = [[0, 0], [1, 0], [1, 1], [0, 1]]


class TestScene(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.root = Path(self.dir.name)
        fixture(self.root)
        self.p = Project(self.root, self.root/"output")

    def tearDown(self):
        self.dir.cleanup()

    def test_homography_and_mask(self):
        im = Image.open(self.p.items["s/0.jpg"][1])
        out = rectify(im, CORNERS, *im.size)
        self.assertLess(np.abs(np.array(out, float)-np.array(im, float)).mean(), 1.2)
        masked = rectify(im, CORNERS, *im.size, [[(.2, .2), (.8, .8)]])
        self.assertEqual(masked.getpixel((60, 40)), (78, 84, 83))
        with self.assertRaises(ValueError):
            rectify(im, CORNERS[::-1], 50, 50)

    def test_paving_edge(self):
        with Image.open(self.p.items["s/1.jpg"][1]) as im:
            rgb = np.asarray(tile(im))
        self.assertTrue((rgb[:, 0] == rgb[:, -1]).all())
        self.assertTrue((rgb[0] == rgb[-1]).all())

    def test_glb_update_and_provenance(self):
        self.assertEqual(len(self.p.items), 2)
        self.assertEqual(self.p.metrics()["agree"], 0)
        self.assertEqual(self.p.metrics()["compared"], 1)
        with self.assertRaises(KeyError):
            self.p.texture("s/2.jpg", CORNERS)
        tex = self.p.texture("s/0.jpg", CORNERS)
        ts = tex.stat().st_mtime_ns
        old, audit = self.p.build()
        self.assertEqual(["a/F1"], audit["changed"])
        self.assertFalse((old/"C-reviewed.glb").exists())
        glb = (old/"B-photo.glb").read_bytes()
        _, version, size, n = struct.unpack_from("<4sIII", glb)
        self.assertEqual((glb[:4], version, size), (b"glTF", 2, len(glb)))
        doc = json.loads(glb[20:20+n])
        lamps = [x["mesh"] for x in doc["nodes"] if x["name"].startswith("L")]
        self.assertEqual(len(lamps), 2)
        self.assertEqual(lamps[0], lamps[1])
        self.assertEqual(len(doc["images"]), 1)
        p2 = Project(self.root, self.root/"output")
        self.assertEqual([], p2.build()[1]["changed"])
        p2.texture("s/1.jpg", CORNERS, [1.4, 1])
        self.assertEqual(["paving"], p2.build()[1]["changed"])
        self.assertEqual(tex.stat().st_mtime_ns, ts)
        p2.texture("s/0.jpg", CORNERS, door=[.5, 2, 3, .3])
        p2.edit("s/0.jpg", tex, "manual_edit")
        new, report = p2.build()
        self.assertEqual(["a/F1"], report["changed"])
        self.assertEqual(glb, (old/"B-photo.glb").read_bytes())
        self.assertTrue((new/"C-reviewed.glb").exists())
        if os.environ.get("GLB_CHECK"):
            import shutil
            shutil.copytree(new, os.environ["GLB_CHECK"])

    def test_reject_relabel(self):
        self.p.save()
        target = self.root/"roads/r/scene.json"
        scene = read(target)
        scene["walls"].reverse()
        write(target, scene)
        with self.assertRaises(ValueError):
            Project(self.root, self.root/"output")

    def test_concave(self):
        self.assertEqual(len(roof_indices([[0, 0], [3, 0], [3, 2], [1, 1], [0, 2]])), 9)

    @unittest.skipUnless(os.environ.get("DISPLAY"), "requires GUI")
    def test_gui(self):
        from studio import Studio
        from tkinter import Tk
        window = Tk()
        try:
            gui = Studio(window, self.p)
            window.update()
            self.assertIsNotNone(gui.photo)
            gui.points = CORNERS
            gui.draw()
            gui.bind()
            window.update()
            self.assertTrue(self.p.tiles["a/F1"])
        finally:
            window.destroy()


if __name__ == "__main__":
    unittest.main()
