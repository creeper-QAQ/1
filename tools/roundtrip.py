"""CI only. The imagery is provided by an emulator. No ground truth campus claims."""
from pathlib import Path
import sys
import tempfile
from scene import Project

if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as output:
        p = Project(Path(sys.argv[1]), output)
        assert p.scene["roads"] and len(p.faces) == 4
        print("Emulator -> desktop:", p.metrics())
        for uid, (frame, photo) in p.items.items():
            if frame["kind"] == "paving":
                p.texture(uid, [[.1,.1],[.9,.1],[.9,.9],[.1,.9]], [1,1])
                break
        revision, report = p.build()
        assert (revision/"B-photo.glb").is_file()
        print("GLB test output:", report["sizes"], "bindings:", list(p.tiles))
        assert not p.build()[1]["changed"]
