package cn.roadlens;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
public final class RoomMeshTest {
    static RoomMesh.Scan wall(long t,float eye,boolean raw){
        float[] pose={1,0,0,0,0,1,0,0,0,0,1,0,eye,0,0,1};
        RoomMesh.Scan s=new RoomMesh.Scan(10,8,pose,t);
        for(int i=0;i<80;i++){
            int x=i%10,y=i/10;
            s.sample(i,2,((x-5)*.085f+.01f-eye)/2,(y-4)*.04f,0x50afcc,raw);
        }
        return s;
    }
    @Test public void worldEvidenceNotFrameCounter()throws Exception{
        RoomMesh m=new RoomMesh();m.apply(wall(10,0,true),false);assertTrue(m.nodes.isEmpty());
        m.apply(wall(150,0,false),true);assertTrue(m.nodes.isEmpty());
        m.apply(wall(300,0,true),true);assertEquals(80,m.nodes.size());assertEquals(0,m.faces.size());
        m.apply(wall(500,0,true),true);assertTrue(m.faces.size()>0);assertEquals(0,m.varied);
        m.apply(wall(700,.24f,true),true);assertTrue(m.varied>40);
        File file=File.createTempFile("mesh",".ply");
        try{m.save(file);RoomMesh.Model model=RoomMesh.Model.read(file);assertEquals(m.faces.size()*3,model.n);assertEquals(-2,model.center[2],.01);}
        finally{file.delete();}
    }
    @Test public void noEdgesAcrossOcclusion(){
        RoomMesh m=new RoomMesh();RoomMesh.Scan s=wall(10,0,true);
        for(int i=0;i<80;i++)if(i%10>=5)s.sample(i,5,0,0,0,true);
        RoomMesh.Overlay o=m.apply(s,true);
        for(int j=0;j<o.n*3;j+=3){
            int a=o.ids[j]%10;for(int k=1;k<3;k++)assertEquals(a<5,o.ids[j+k]%10<5);
        }
        assertEquals(0,m.apply(new RoomMesh.Scan(10,8,s.pose,300),true).n);
    }
}
