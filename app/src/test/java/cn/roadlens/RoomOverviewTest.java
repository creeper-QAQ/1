package cn.roadlens;

import java.io.File;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;

public class RoomOverviewTest {
    static final int W=32,H=56,N=(W-1)*(H-1)*2;
    final RoomOverview shape=new RoomOverview();
    final RoomMesh strict=new RoomMesh();
    static RoomMesh.Scan plane(float tx,float z){
        float[] pose={1,0,0,0,0,1,0,0,0,0,1,0,tx,0,0,1};
        RoomMesh.Scan s=new RoomMesh.Scan(W,H,pose,1000);
        for(int i=0;i<W*H;i++)s.sample(i,z,(i%W+.5f)*2/W-1,(i/W+.5f)*2/H-1,0xa56071,false);
        return s;
    }
    RoomMesh.Overlay feed(RoomMesh.Scan s,boolean commit){
        float[] m={1,0,0,0,0,1,0,0,0,0,-1,-1,-s.pose[12],0,-.1f,0};
        RoomMesh.Overlay o=strict.apply(s,true);
        shape.update(s,o,m,commit);
        return o;
    }
    @Test public void firstEstimateIsNotEvidenceEvenAfterRepeatedViews()throws Exception{
        RoomMesh.Scan s=plane(0,2);
        feed(s,false);assertEquals(0,shape.faces);
        assertEquals(N,feed(s,true).n);
        assertEquals(N,shape.faces);assertEquals(W*H,shape.vertices);
        for(int n=0;n<10;n++)feed(s,true);
        assertEquals(N,shape.faces);assertEquals(N,shape.visible);
        assertEquals(0,strict.faces.size());assertEquals(0,strict.nodes.size());assertEquals(0,strict.varied);
        File dir=Files.createTempDirectory("room").toFile(),file=new File(dir,"overview.ply");
        try{
            shape.save(file);
            RoomMesh.Model read=RoomMesh.Model.read(file);
            assertEquals(N*3,read.n);
            assertEquals(0,read.vertices.get(6),0);
        }finally{file.delete();dir.delete();}
    }
    @Test public void sideStepReusesTheOverlapAndRevisitDoesNotGrow(){
        feed(plane(0,2),true);
        feed(plane(.5f,2),true);
        int extra=4*(H-1)*2;
        assertEquals(N-extra,shape.visible);
        assertEquals(N+extra,shape.faces);
        feed(plane(0,2),true);
        assertEquals(N,shape.visible);assertEquals(N+extra,shape.faces);
    }
    @Test public void closerObjectHidesWallAndAnEmptyFrameCannotAddGeometry(){
        feed(plane(0,2),true);
        feed(plane(0,1),false);
        assertEquals(0,shape.visible);assertEquals(N,shape.faces);
        feed(plane(0,0),true);assertEquals(0,shape.visible);assertEquals(N,shape.faces);
        feed(plane(0,1),true);assertEquals(2*N,shape.faces);
        feed(plane(0,2),true);assertEquals(N,shape.visible);assertEquals(2*N,shape.faces);
    }
    @Test public void holesAndDiscontinuitiesStayOpen(){
        RoomMesh.Scan s=plane(0,2);
        for(int i=0;i<W*H;i++){
            if(i%W==16)s.depth[i]=0;
            else if(i%W>=24)s.sample(i,1,(i%W+.5f)*2/W-1,(i/W+.5f)*2/H-1,0,false);
        }
        feed(s,true);assertEquals(N-3*2*(H-1),shape.faces);
        for(int i=0;i<shape.faces;i++){
            int a=shape.indices[3*i],b=shape.indices[3*i+1],c=shape.indices[3*i+2];
            assertEquals(shape.xyz[3*a+2],shape.xyz[3*b+2],0);
            assertEquals(shape.xyz[3*a+2],shape.xyz[3*c+2],0);
        }
    }
}
