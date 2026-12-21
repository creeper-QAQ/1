import tempfile
import unittest
from pathlib import Path
from osm_to_campus import convert


class TestOSM(unittest.TestCase):
    def test_selective(self):
        with tempfile.TemporaryDirectory() as tmp:
            f = Path(tmp)/"sample.osm"
            f.write_text("""<osm>
             <node id="1" lat="0" lon="0"><tag k="highway" v="street_lamp"/></node>
             <node id="2" lat="0" lon="0.0002"/>
             <node id="3" lat="0.0002" lon="0"/>
             <way id="11"><nd ref="1"/><nd ref="2"/><tag k="highway" v="footway"/></way>
             <way id="12"><nd ref="1"/><nd ref="2"/><tag k="highway" v="path"/><tag k="access" v="private"/></way>
             <way id="13"><nd ref="1"/><nd ref="2"/><nd ref="3"/><nd ref="1"/><tag k="building" v="yes"/></way>
             </osm>""")
            result, stats = convert(f)
            self.assertEqual(1, stats["skipped_ways"])
            self.assertEqual(["n1","w11","w13"], [v["id"] for v in result["features"]])

    def test_empty(self):
        with tempfile.TemporaryDirectory() as tmp:
            f = Path(tmp)/"empty.osm"
            f.write_text("<osm/>")
            with self.assertRaises(ValueError):
                convert(f)


if __name__ == "__main__":
    unittest.main()
