package studio.foodlens;

import java.io.*;
import java.util.*;

public final class TrayHeadCheck {
    public static void main(String[] args)throws Exception{
        Plate a=new Plate(.30f,.50f,.20f,1);
        Plate b=new Plate(.73f,.52f,.19f,1);
        Plate distractor=new Plate(.11f,.15f,.12f,1);
        Plate seed=new Plate(.33f,.54f,.18f,.28f);
        Plate[] result=TrayHead.refine(new Plate[]{a,distractor},new Plate[]{b,seed});
        assert result.length==2&&result[0]==a&&result[1]==b;
        assert TrayHead.refine(new Plate[]{a},new Plate[0])[0]==a;
        Engine.Scan frame=new Engine.Scan(new int[512*512]);
        frame.tray=true;frame.maxObjects=4;
        for(int y=54;y<74;y++)for(int x=36;x<92;x++){
            int i=y*128+x;
            frame.instances[i]=x<64?1:2;
            frame.ids[i]=frame.raw[i]=x<64?61:64;
        }
        // Both plates intersect both objects, but each owns exactly one.
        for(int side=0;side<2;side++){
            float cx=side==0?.33f:.67f;
            Meal meal=frame.portion(cx,.5f,.23f);
            assert meal.items.size()==1&&meal.items.get(0).id==(side==0?61:64);
            assert frame.original(cx,.5f,.23f).items.size()==1;
            assert Polygons.trace(frame,meal,cx,.5f,.23f).size()==1;
        }
        for(int i=0;i<frame.ids.length;i++)if(frame.ids[i]==64)frame.ids[i]=61;
        assert Polygons.trace(frame,frame.portion(.33f,.5f,.23f),.33f,.5f,.23f).size()==1;
        assert frame.portion(.5f,.5f,.45f).items.size()==1;
        System.out.println("Per-instance plate assignment and annotation OK");
        try(Engine engine=new Engine(new FileInputStream("assets/meal.onnx"))){
            engine.trayHead=new TrayHead(new FileInputStream("assets/trays.onnx"));
            for(int color:new int[]{0xff000000,0xffffffff,0xff727272,0xff94684b}){
                int[] rgb=new int[512*512];Arrays.fill(rgb,color);
                Engine.Scan base=engine.run(rgb,true,false),test=engine.run(rgb,true,true);
                assert !base.tray;
                assert test.portion(.5f,.5f,.45f).items.isEmpty():Integer.toHexString(color);
                assert !test.tray;
                assert Arrays.equals(base.ids,test.ids);
            }
        }
        System.out.println("Tray head, empty frames, ordinary scene fallback and rim association OK");
    }
}
