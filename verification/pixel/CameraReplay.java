package studio.foodlens;
import java.util.*;

/** One synthetic rear camera buffer, two preprocessing paths. No access to the user's camera. */
final class CameraReplay {
    private static final int W=1280,H=720;
    private static final float ASPECT=1440f/3120;
    static byte[] sensor(int[] rgb){
        byte[] frame=new byte[W*H*3/2];
        Arrays.fill(frame,0,W*H,(byte)114);
        Arrays.fill(frame,W*H,frame.length,(byte)128);
        int n=Math.round(W*ASPECT);
        for(int y=0;y<n;y++)for(int x=0;x<n;x++){
            int u=(H-n)/2+x,v=(W-n)/2+y;
            int pixel=rgb[(y*512/n)*512+x*512/n],r=pixel>>16&255,g=pixel>>8&255,b=pixel&255;
            int i=(H-1-u)*W+v;
            frame[i]=(byte)(16+((66*r+129*g+25*b+128)>>8));
            if((x%2==0)&&(y%2==0)){
                int k=W*H+((H-1-u)/2)*W+(v&~1);
                frame[k]=(byte)(128+((112*r-94*g-18*b+128)>>8));
                frame[k+1]=(byte)(128+((-38*r-74*g+112*b+128)>>8));
            }
        }
        return frame;
    }
    static String measure(Engine engine,byte[] nv21,String name,boolean legacy)throws Exception{
        long t=System.nanoTime();
        int[] pixels=legacy?LegacyInput.rgb(nv21,W,H,90,ASPECT):CameraInput.rgb(nv21,W,H,90,ASPECT);
        Engine.Scan scan=engine.run(pixels,false);
        double total=(System.nanoTime()-t)/1e6;
        Set<Integer> ids=new TreeSet<>();
        for(Meal.Item a:scan.portion(.5f,.5f,.45f*(legacy?ASPECT:1)).items)ids.add(a.id);
        return String.format(Locale.US,"%s %s %.3f %.3f 0 0 %s",legacy?"old":engine.multiScale?"dual":"square",name,scan.infer,total,ids);
    }
}
