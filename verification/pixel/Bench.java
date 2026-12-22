package studio.foodlens;
import android.app.Activity;
import android.graphics.*;
import android.os.Bundle;
import android.util.Log;
import android.view.WindowManager;
import android.widget.TextView;
import java.io.*;
import java.util.*;

public class Bench extends Activity {
    private TextView status;
    private PrintWriter report;
    private final Map<String,int[]> baseline=new HashMap<>();
    private void log(String s){
        Log.i("FoodBench",s);report.println(s);report.flush();
        runOnUiThread(()->status.setText(s));
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        status=new TextView(this);status.setPadding(45,180,45,20);status.setText("FoodLens · Pixel benchmark");
        setContentView(status);
        new Thread(()->{
            try(PrintWriter out=new PrintWriter(new File(getExternalFilesDir(null),"results"))){
                report=out;
                String[] names=getAssets().list("test");
                Arrays.sort(names);
                if(getIntent().getBooleanExtra("camera",false)){
                    try(Engine eng=new Engine(new Lite(this,"gpu32"))){
                        eng.threshold=.30f;eng.iou=.55f;
                        for(int i=0;i<4;i++)eng.run(load(names[i]),false);
                        int i=0;
                        for(String name:names){
                            byte[] frame=CameraReplay.sensor(load(name));
                            eng.multiScale=false;
                            boolean first=i++%2==0;
                            log(CameraReplay.measure(eng,frame,name,first));
                            log(CameraReplay.measure(eng,frame,name,!first));
                            eng.multiScale=true;
                            log(CameraReplay.measure(eng,frame,name,false));
                        }
                    }
                }else for(String mode:new String[]{"onnx","gpu","gpu32","xnn","xnn","gpu32","gpu","onnx"}){
                    try{measure(names,mode);}catch(Throwable e){log("ERROR "+mode+" "+e);Log.e("FoodBench",mode,e);}
                }
                log("DONE");
            }catch(Exception e){Log.e("FoodBench","fatal",e);}
        }).start();
    }
    int[] load(String name)throws IOException{
        int[] pixels=new int[512*512];
        try(InputStream f=getAssets().open("test/"+name)){
            Bitmap raw=BitmapFactory.decodeStream(f);int w=raw.getWidth(),h=raw.getHeight(),n=Math.min(w,h);
            Bitmap b=Bitmap.createScaledBitmap(Bitmap.createBitmap(raw,(w-n)/2,(h-n)/2,n,n),512,512,true);
            b.getPixels(pixels,0,512,0,0,512,512);b.recycle();
        }
        return pixels;
    }
    void measure(String[] names,String mode)throws Exception{
        log("START "+mode);
        try(Engine eng=mode.equals("onnx")?new Engine(getAssets().open("meal.onnx")):new Engine(new Lite(this,mode))){
            for(int i=0;i<4;i++)eng.run(load(names[i]),false);
            for(String name:names){
                int[] rgb=load(name);
                long t=System.nanoTime();
                Engine.Scan scan=eng.run(rgb,false);
                double total=(System.nanoTime()-t)/1e6;
                Set<Integer> ids=new TreeSet<>();
                for(Meal.Item a:scan.portion(.5f,.5f,.45f).items)ids.add(a.id);
                if(mode.equals("onnx")&&!baseline.containsKey(name))baseline.put(name,scan.ids);
                int inter=0,union=0;
                for(int i=0;i<scan.ids.length;i++){
                    int a=scan.ids[i],b=baseline.get(name)[i];
                    if(a!=0&&a==b)inter++;
                    if(a!=0||b!=0)union++;
                    if(a!=0&&b!=0&&a!=b)union++;
                }
                log(String.format(Locale.US,"%s %s %.3f %.3f %d %d %s",mode,name,scan.infer,total,inter,union,ids));
            }
        }
    }
}
