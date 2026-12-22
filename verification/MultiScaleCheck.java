package studio.foodlens;
import java.util.*;

public final class MultiScaleCheck {
    private static Engine.Box box(int id,float score){
        return new Engine.Box(0,id,score,new float[4*Engine.A]);
    }
    private static void fill(Engine.Scan scan,int start,int stop,int id){
        for(int y=start;y<stop;y++)for(int x=start;x<stop;x++)scan.instances[y*128+x]=id;
    }
    public static void main(String[] args){
        Engine.Scan primary=new Engine.Scan(new int[512*512],103);
        Engine.Scan reduced=new Engine.Scan(new int[512*512]);
        primary.cutoff=.3f;primary.maxObjects=4;
        Arrays.fill(primary.features,0,1024,1f);
        fill(primary,16,48,1);
        fill(primary,60,72,2);
        fill(reduced,34,54,1);
        fill(reduced,74,84,2);
        MultiScale merge=new MultiScale();
        merge.collect(primary,Arrays.asList(box(2,.35f),box(8,.32f)),false);
        merge.collect(reduced,Arrays.asList(box(2,.34f),box(7,.85f)),true);
        Personal head=new Personal(103);
        float[] x=new float[Personal.D];x[0]=1;head.add(x,103);head.fit();
        merge.combine(primary,head);
        assert primary.raw[20*128+20]==2; // Two weak masks agree.
        assert primary.raw[64*128+64]==0; // Unconfirmed low confidence.
        assert primary.raw[85*128+85]==7; // Strong smaller view mapped to original.
        assert primary.ids[85*128+85]==103&&primary.personal[103];
        assert primary.rawScores[8]==0;
        assert primary.original(.5f,.5f,.49f).items.size()==2;
        assert Polygons.trace(primary,primary.portion(.5f,.5f,.49f),.5f,.5f,.49f).size()==2;
        System.out.println("Multi-scale fusion, projection and personalization OK");
    }
}
