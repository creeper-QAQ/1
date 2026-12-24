package cn.roadlens;

import com.google.ar.core.*;
import java.nio.FloatBuffer;
import android.util.Log;

/** Snapshot on the GL thread even during pre-roll. Never create an anchor per tile. */
final class PlaneFeed {
    final SurfaceGrid grid=new SurfaceGrid();
    long checked;
    int failures;
    void invalidate(){checked=0;grid.refresh();}
    void update(Session session,Pose reference,long now){
        if(checked>0&&now-checked<180000000L)return;
        checked=now;grid.refresh();
        try{
            Pose inverse=reference.inverse();
            for(Plane plane:session.getAllTrackables(Plane.class)){
                if(plane.getTrackingState()!=TrackingState.TRACKING||plane.getSubsumedBy()!=null)continue;
                FloatBuffer shape=plane.getPolygon().duplicate();
                if(shape.remaining()<6||shape.remaining()>2048)continue;
                float[] matrix=new float[16],outline=new float[shape.remaining()];
                inverse.compose(plane.getCenterPose()).toMatrix(matrix,0);
                shape.get(outline);
                grid.observe(matrix,outline);
                if(grid.active==SurfaceGrid.MAX_WINDOWS)break;
            }
        }catch(RuntimeException unavailable){
            grid.refresh();
            if(failures++==0)Log.w("RoadLens","Plane data unavailable, using local depth",unavailable);
        }
    }
}
