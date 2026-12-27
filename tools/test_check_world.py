"""Minimal independent terrain mesh, plus corruption checks for the exported coordinate frame."""
import io
import json
import unittest
from zipfile import ZipFile

from check_world import check


class TerrainExportTest(unittest.TestCase):
    def fixture(self, replace=None):
        stream = io.BytesIO()
        surface = {"columns": 2, "rows": 2, "xy0": [1, 2], "spacingXY": [10, 15],
                   "meters": [30, 32, 36, 39], "datumM": 30}
        obj = ("mtllib scene.mtl\no terrain\nusemtl terrain\n"
               "v 1 2 0\nv 11 2 2\nv 1 17 6\nv 11 17 9\n"
               "f -4 -3 -1\nf -4 -1 -2\n")
        items = {
            "campus.geojson": "{}", "PROMPT.md": "", "SOURCES.txt": "fixture",
            "scene.json": json.dumps({"axis": "east_north_up", "originLonLat": [0, 0],
                                      "terrain": surface, "walls": [], "roads": [], "areas": []}),
            "scene.obj": obj, "scene.mtl": "newmtl terrain\n", "observations.jsonl": "",
            "targets.json": json.dumps({"targets": [{"id": "ground", "confirmedFrames": [],
                                                      "candidateFrames": [], "state": "unseen"}]}),
            "itinerary.json": '{"steps":[]}',
            "trajectory.csv": "east_m,north_m,ground_z_m,camera_z_m\n6,9.5,4.5,6.05\n",
        }
        with ZipFile(stream, "w") as archive:
            for name, data in items.items():
                if replace and name == replace[0]:
                    data = data.replace(replace[1], replace[2])
                archive.writestr(name, data)
        stream.seek(0)
        return stream

    def test_interpolated_trajectory_and_grid(self):
        self.assertEqual(2, check(self.fixture())["terrain_faces"])

    def test_corrupt_mesh(self):
        with self.assertRaisesRegex(ValueError, "terrain vertex"):
            check(self.fixture(("scene.obj", "v 11 2 2", "v 11 2 4")))

    def test_diagonal_order(self):
        with self.assertRaisesRegex(ValueError, "terrain faces"):
            check(self.fixture(("scene.obj", "f -4 -3 -1", "f -4 -3 -2")))

    def test_camera_height(self):
        with self.assertRaisesRegex(ValueError, "track camera"):
            check(self.fixture(("trajectory.csv", "6.05", "1.55")))


if __name__ == "__main__":
    unittest.main()
