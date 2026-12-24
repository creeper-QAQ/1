"""Development-only GLES2 test. Run from the repo root on Linux with Mesa, cffi and NumPy."""
import json
import os
import re
from pathlib import Path
import cffi
import numpy as np

os.environ.setdefault("EGL_PLATFORM","surfaceless")
ffi=cffi.FFI()
ffi.cdef("""
void *eglGetDisplay(void *);
int eglInitialize(void *,int *,int *);
int eglBindAPI(unsigned);
int eglChooseConfig(void *,int *,void **,int,int *);
void *eglCreatePbufferSurface(void *,void *,int *);
void *eglCreateContext(void *,void *,void *,int *);
int eglMakeCurrent(void *,void *,void *,void *);
unsigned glCreateShader(unsigned);
void glShaderSource(unsigned,int,const char **,const int *);
void glCompileShader(unsigned);
void glGetShaderiv(unsigned,unsigned,int *);
void glGetShaderInfoLog(unsigned,int,int *,char *);
unsigned glCreateProgram();
void glAttachShader(unsigned,unsigned);
void glLinkProgram(unsigned);
void glGetProgramiv(unsigned,unsigned,int *);
void glUseProgram(unsigned);
void glClearColor(float,float,float,float);
void glClear(unsigned);
int glGetUniformLocation(unsigned,const char *);
int glGetAttribLocation(unsigned,const char *);
void glUniform1f(int,float);
void glUniformMatrix4fv(int,int,unsigned char,const float *);
void glVertexAttribPointer(unsigned,int,unsigned,unsigned char,int,const void *);
void glEnableVertexAttribArray(unsigned);
void glEnable(unsigned);
void glBlendFunc(unsigned,unsigned);
void glDrawArrays(unsigned,int,int);
void glReadPixels(int,int,int,int,unsigned,unsigned,void *);
unsigned glGetError();
const unsigned char *glGetString(unsigned);
""")
e=ffi.dlopen("libEGL.so.1")
gl=ffi.dlopen("libGLESv2.so.2")
nil=ffi.NULL
d=e.eglGetDisplay(nil)
assert e.eglInitialize(d,nil,nil)
assert e.eglBindAPI(0x30a0)
cfg=ffi.new("void **")
n=ffi.new("int *")
assert e.eglChooseConfig(d,[0x3024,8,0x3023,8,0x3022,8,0x3040,4,0x3033,1,0x3038],cfg,1,n)
assert n[0]
surface=e.eglCreatePbufferSurface(d,cfg[0],[0x3057,256,0x3056,256,0x3038])
context=e.eglCreateContext(d,cfg[0],nil,[0x3098,2,0x3038])
assert e.eglMakeCurrent(d,surface,surface,context)
print(ffi.string(gl.glGetString(0x1f01)))
src=Path("app/src/main/java/cn/roadlens/GuidePainter.java").read_text()
def literal(code,derivatives=True):
    code=re.sub(r'\(derivatives\?(".*?"):(".*?")\)',lambda m:m.group(1 if derivatives else 2),code)
    return "".join(json.loads(x) for x in re.findall(r'"(?:[^"\\]|\\.)*"',code)).encode()
vs=literal(src.split("String vs=")[1].split("String fs(")[0])
frag=src.split("String fs(boolean derivatives){")[1].split("void init()")[0]
def shader(kind,code):
    obj=gl.glCreateShader(kind)
    string=ffi.new("char[]",code)
    gl.glShaderSource(obj,1,[string],nil)
    gl.glCompileShader(obj)
    gl.glGetShaderiv(obj,0x8b81,n)
    if not n[0]:
        log=ffi.new("char[2048]")
        gl.glGetShaderInfoLog(obj,2048,nil,log)
        raise RuntimeError(ffi.string(log))
    return obj

def pipeline(derivatives,pixels):
    p=gl.glCreateProgram()
    gl.glAttachShader(p,shader(0x8b31,vs))
    gl.glAttachShader(p,shader(0x8b30,literal(frag,derivatives)))
    gl.glLinkProgram(p)
    gl.glGetProgramiv(p,0x8b82,n)
    assert n[0]
    gl.glUseProgram(p)
    gl.glEnable(0x0be2)
    gl.glBlendFunc(0x0302,0x0303)
    for name,value in [(b"pixels",pixels),(b"focus",0.),(b"opacity",1.)]:
        gl.glUniform1f(gl.glGetUniformLocation(p,name),value)
    gl.glClearColor(0,0,0,1)
    return p

def layout(p,verts):
    # Match GuidePainter.STRIDE and supply age even when colour is disabled.
    assert "STRIDE=8;" in src
    data=ffi.new("float[]",verts)
    for name,dim,offset in [(b"position",3,0),(b"tri",3,3),(b"mode",1,6),(b"age",1,7)]:
        a=gl.glGetAttribLocation(p,name)
        assert a>=0
        gl.glVertexAttribPointer(a,dim,0x1406,0,32,data+offset)
        gl.glEnableVertexAttribArray(a)
    return data  # Keep client buffer alive until after drawing.

def sweep(derivatives,side,pixels,plane):
    p=pipeline(derivatives,pixels)
    # Two adjacent triangles meet along the horizontal edge. Translate the
    # complete edge through one pixel in 32 steps, testing both sides at once.
    verts=[]
    for sign in [1,-1]:
        for i,(x,y) in enumerate([(-side/2,0),(side/2,0),(0,sign*side)]):
            if plane:
                u,v=x/side+1/3,y/side
                verts.extend([x/128,y/128,0,u,v,u+v,4,1])
            else:
                verts.extend([x/128,y/128,0,int(i==0),int(i==1),int(i==2),0,1])
    data=layout(p,verts)
    arr=ffi.new("unsigned char[]",8*4)
    peaks=[]
    for tick in range(32):
        gl.glClear(0x4000)
        mat=[1,0,0,0,0,1,0,0,0,0,1,0,0,tick/(128*32),0,1]
        gl.glUniformMatrix4fv(gl.glGetUniformLocation(p,b"clip"),1,0,mat)
        gl.glDrawArrays(4,0,6)
        gl.glReadPixels(128,124,1,8,0x1908,0x1401,arr)
        assert gl.glGetError()==0
        peaks.append(int(np.frombuffer(ffi.buffer(arr),dtype=np.uint8)[1::4].max()))
    print("derivatives",derivatives,"plane",plane,"edge",side,"pixels",pixels,
          "peak_range",min(peaks),max(peaks),"blank_positions",peaks.count(0))
    return min(peaks)
def pulse(derivatives):
    # Three points inside one 48 px cell. The leftmost is on a grid line,
    # while the other two are away from all three families of lines.
    p=pipeline(derivatives,1.2)
    mat=[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]
    gl.glUniformMatrix4fv(gl.glGetUniformLocation(p,b"clip"),1,0,mat)
    def sample(t,colour=1,mode=4,focus=0):
        verts=[]
        for x,y in [(-48,-48),(96,-48),(-48,96)]:
            u,v=x/48,.30+y/48
            verts.extend([x/128,y/128,0,u,v,u+v,mode,0 if mode==4 else 1])
        data=layout(p,verts)
        for key,value in [(b"elapsed",t),(b"colour",colour),(b"focus",focus)]:
            gl.glUniform1f(gl.glGetUniformLocation(p,key),value)
        gl.glClear(0x4000)
        gl.glDrawArrays(4,0,3)
        arr=ffi.new("unsigned char[]",4*18)
        gl.glReadPixels(128,128,18,1,0x1908,0x1401,arr)
        assert gl.glGetError()==0
        row=np.frombuffer(ffi.buffer(arr),dtype=np.uint8).reshape(18,4)
        assert not row[[14,17],:3].any(), "pulse filled a tile"
        return tuple(row[0,:3])
    white=sample(0)
    assert min(white)>60
    assert sample(.075)!=white
    assert sample(.075,colour=0)==sample(.32)==sample(1)==white
    assert sample(.075,focus=1)==(0,0,0)
    blue=sample(.075,mode=6)
    assert blue[2]>blue[0] and blue[2]>0
    print("derivatives",derivatives,"plane preview, edge pulse, clear interior, mute, expiry and gaps OK")

if __name__=="__main__":
    for derivative in (True,False):
        for plane in (False,True):
            for side,pixels in [(22,.75),(39,1.2),(58,1.8)]:
                assert sweep(derivative,side,pixels,plane)>0
        pulse(derivative)
