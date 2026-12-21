package cn.roadlens;

import java.io.*;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ArchiveTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    // Explicit unit-test fixture: no phone data, no encoded file, no decoder under test here.
    File add(File road,String id,int dir,boolean readable)throws Exception{
        File take=Archive.dir(new File(road,"sessions"),id);
        Archive.save(new File(take,"session.json"),new JSONObject().put("frames",12).put("readable",readable));
        Archive.write(new File(take,"video.mp4"),"metadata-fixture-only");
        StringBuilder rows=new StringBuilder(Sample.HEADER+"\n");
        for(int i=1;i<=35;i++){
            Sample a=CoverageTest.a(i,dir,i);
            Vision.Result r=new Vision.Result();r.motion=4;
            rows.append(a.csv(r,50)).append("\n");
        }
        Archive.write(new File(take,"quality_samples.csv"),rows.toString());return take;
    }
    @Test public void appendReloadExportAndDelete()throws Exception{
        File project=Archive.create(tmp.getRoot(),"project","P");
        File road=Archive.create(new File(project,"roads"),"road","Walk");
        Archive.save(new File(road,"reference.json"),CoverageTest.road().json());
        add(road,"01",0,true);Archive.Review first=Archive.review(road,true);
        assertEquals(3,first.c.counts[Coverage.PASS]);assertEquals(2,first.c.tasks.size());
        add(road,"02",0,true);assertEquals(0,Archive.review(road,true).solved);
        add(road,"03",270,false);assertEquals(1,Archive.review(road,true).broken);
        File corrected=add(road,"04",90,true);Archive.Review last=Archive.review(road,true);
        assertEquals(3,last.solved);assertEquals(6,Archive.obj(new File(road,"coverage.json")).getInt("passed"));
        assertEquals(1,Archive.obj(new File(road,"reshoot_tasks.json")).getJSONArray("open").length());
        Archive.remove(corrected);assertEquals(3,Archive.review(road,true).c.counts[Coverage.PASS]);
        assertTrue(Archive.read(new File(road,"report.md")).contains("补拍"));
    }
}
