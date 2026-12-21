"""Typed test geometry only. No room, device accuracy or field data implied."""
import os
import shutil
import struct
import tempfile
import unittest
from pathlib import Path

from PIL import Image
from scene import read, write
from space_glb import rooms

class SpaceModelTest(unittest.TestCase):
    def test_visibility_and_isolation(self):
        with tempfile.TemporaryDirectory() as d:
            path=Path(d)
            base=path/"roads/free"
            base.mkdir(parents=True)
            write(base/"space_report.json",{})
            header=b"ply\nformat binary_little_endian 1.0\nelement vertex 6\nelement face 2\nend_header\n"
            for i,ident in enumerate(["first","first","independent"]):
                take=base/"sessions"/str(i)
                frame=take/"keyframes"
                frame.mkdir(parents=True)
                write(take/"space.json",{"scanId":ident})
                write(take/"session.json",{"readable":True})
                with (take/"room.ply").open("wb") as f:
                    f.write(header)
                    for z in (-2,-3):
                        for x,y in [(-.45,-.5),(.45,-.5),(.4,.5)]:
                            f.write(struct.pack("<fff4B",x,y,z,128,188,71,1))
                    for k in (0,3):
                        f.write(struct.pack("<BIII",3,k,k+1,k+2))
                if i==0:
                    Image.new("RGB",(100,100),(120,42,12)).save(frame/"depth_1.jpg")
                    data=dict(cameraToAnchor=[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],
                              anchorToClip=[1,0,0,0,0,1,0,0,0,0,-1,-1,0,0,-.04,0],
                              width=100,height=100,cx=50,cy=50,fx=80,fy=80,depthMM=[2000]*16,rows=4,cols=4)
                    write(frame/"depth_1.json",data)
            out=rooms(path,path/"build")
            audit=read(out/"space_audit.json")
            self.assertEqual(2,len(audit))
            self.assertEqual("1",audit[0]["take"])
            self.assertEqual(1,audit[0]["photoFaces"])
            self.assertEqual(1,audit[0]["colorFaces"])
            self.assertEqual(0,audit[1]["photoFaces"])
            if os.environ.get("GLB_CHECK"):
                for file in out.glob("*.glb"):
                    shutil.copy(file,os.environ["GLB_CHECK"])

    def test_empty(self):
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(ValueError):
                rooms(Path(d))

if __name__=="__main__":
    unittest.main()
