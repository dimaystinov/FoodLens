package studio.foodlens;

import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;

/** Local image classification check. Uses the same square and ROI as verification/Check.java. */
final class Demo {
    interface Analyzer {Engine.Scan run(int[] rgb)throws Exception;}
    private final MainActivity a;
    private final int theme=android.R.style.Theme_Material_Light_Dialog_Alert;
    private final List<Result> results=new ArrayList<>();
    private final Analyzer analyze;
    private volatile boolean cancelled;
    private AlertDialog progress,reportWindow;
    private static final float R=.45f;
    private static final class Result {
        String file;
        Bitmap image;
        Meal meal;
        int[] ids;
        float[] scores;
        boolean[] personal;
        final Set<Integer> hits=new TreeSet<>(), missed=new TreeSet<>(), extra=new TreeSet<>();
        long ms;
    }

    Demo(MainActivity a,Analyzer analyze){this.a=a;this.analyze=analyze;}

    void start(java.util.concurrent.ExecutorService worker,Runnable done){
        progress=new AlertDialog.Builder(a,theme).setTitle("FoodSeg103")
            .setMessage("Подготовка фотографий…").setNegativeButton("Остановить",(d,i)->cancelled=true)
            .setOnCancelListener(d->cancelled=true).show();
        worker.execute(()->{
            try(BufferedReader in=new BufferedReader(new InputStreamReader(a.getAssets().open("demo/index.txt")))){
                String row,backend=null;float threshold=0,iou=0;boolean personal=false,multiScale=false;
                while((row=in.readLine())!=null&&!cancelled&&!a.isDestroyed()){
                    String[] fields=row.split(" ");
                    Result result=new Result();result.file=fields[0];
                    int n=results.size()+1;
                    a.runOnUiThread(()->{if(progress.isShowing())progress.setMessage("Распознавание · "+n+" из 24");});
                    int[] rgb=new int[512*512];
                    try(InputStream f=a.getAssets().open("demo/"+result.file)){
                        Bitmap raw=BitmapFactory.decodeStream(f);
                        int w=raw.getWidth(),h=raw.getHeight(),size=Math.min(w,h);
                        Bitmap crop=Bitmap.createBitmap(raw,(w-size)/2,(h-size)/2,size,size);
                        result.image=Bitmap.createScaledBitmap(crop,512,512,true);
                        result.image.getPixels(rgb,0,512,0,0,512,512);
                        if(raw!=result.image)raw.recycle();
                        if(crop!=raw&&crop!=result.image)crop.recycle();
                    }
                    Engine.Scan scan=analyze.run(rgb);
                    if(backend!=null&&!backend.equals(scan.mode))throw new IOException("Backend changed");
                    backend=scan.mode;threshold=scan.cutoff;iou=scan.nms;personal=scan.trained;multiScale=scan.multiScale;
                    result.meal=scan.portion(.5f,.5f,R);
                    result.ms=scan.ms;result.ids=scan.ids;result.scores=scan.scores;result.personal=scan.personal;
                    for(int i=1;i<fields.length;i++)result.missed.add(Integer.parseInt(fields[i]));
                    for(Meal.Item item:result.meal.items){
                        if(result.missed.remove(item.id))result.hits.add(item.id);else result.extra.add(item.id);
                    }
                    results.add(result);
                }
                if(!cancelled&&results.size()!=24)throw new IOException("Incomplete demo");
                String config=("onnx".equals(backend)?"CPU":"gpu32".equals(backend)?"GPU 32":"GPU 16")+
                    (multiScale?" · два масштаба":"")+(personal?" · с обучением":"")+" · порог "+Math.round(threshold*100)+"%"+" · IoU "+Math.round(iou*100)+"%";
                a.runOnUiThread(()->{if(!a.isDestroyed()&&!cancelled){progress.dismiss();report(config);}});
            }catch(Exception|LinkageError e){
                android.util.Log.e("FoodLens","Demo failed",e);
                a.runOnUiThread(()->{if(!a.isDestroyed()){progress.dismiss();a.toast("Не удалось завершить демо. Повторите проверку.");}});
            }finally{a.runOnUiThread(()->{if(!a.isDestroyed()){if(reportWindow==null)done.run();else reportWindow.setOnDismissListener(d->done.run());}});}
        });
    }

    private String names(Set<Integer> ids){
        List<String> names=new ArrayList<>();
        for(int id:ids)names.add(a.db[id].name);
        return names.isEmpty()?"—":String.join(", ",names);
    }
    private String percent(int n,int d){return d==0?"—":a.num(100.0*n/d)+"%";}

    private void report(String config){
        int tp=0,fp=0,fn=0,exact=0;
        long[] times=new long[results.size()];
        LinearLayout body=a.group(false);body.setPadding(a.dp(18),a.dp(8),a.dp(18),a.dp(10));
        ScrollView scroll=new ScrollView(a);scroll.addView(body);
        for(int i=0;i<results.size();i++){
            Result r=results.get(i);tp+=r.hits.size();fp+=r.extra.size();fn+=r.missed.size();times[i]=r.ms;
            if(r.missed.isEmpty()&&r.extra.isEmpty())exact++;
        }
        Arrays.sort(times);
        String summary="Точность "+percent(tp,tp+fp)+"    Полнота "+percent(tp,tp+fn)+
            "\nВерно "+tp+"  ·  Лишних "+fp+"  ·  Пропусков "+fn+"\nПолное совпадение на "+exact+" из "+results.size()+" фото";
        String speed=config+"\nМедиана анализа "+a.num((times[11]+times[12])/2.)+" мс";
        android.util.Log.i("FoodLens","FoodSeg103 "+summary.replace('\n',' ')+" "+speed.replace('\n',' '));
        body.addView(a.text(summary,16,MainActivity.INK,true));a.gap(body,8);
        body.addView(a.text(speed,14,MainActivity.MUTED,false));a.gap(body,8);
        body.addView(a.text("Проверяем продукты в центральном круге. Вес и КБЖУ в эталоне отсутствуют. Нажмите на фото для сравнения.",14,MainActivity.MUTED,false));
        for(int i=0;i<results.size();i++){
            int index=i;
            Result r=results.get(i);
            LinearLayout row=a.group(true);row.setPadding(0,a.dp(10),0,a.dp(10));
            ImageView image=new ImageView(a);image.setImageBitmap(r.image);
            row.addView(image,a.dp(76),a.dp(76));a.gap(row,10);
            LinearLayout info=a.group(false);
            int total=r.hits.size()+r.missed.size();
            info.addView(a.text((i+1)+"   ·   "+r.hits.size()+" из "+total+"   ·   "+r.ms+" мс",15,MainActivity.INK,true));
            a.gap(info,4);
            info.addView(a.text(names(r.hits),14,0xff086442,false));
            if(!r.extra.isEmpty())info.addView(a.text("Лишних "+r.extra.size(),14,0xffa34511,false));
            row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            row.setOnClickListener(v->detail(index));body.addView(row,-1,-2);
        }
        reportWindow=new AlertDialog.Builder(a,theme).setTitle("FoodSeg103 · 24 фото").setView(scroll)
            .setNegativeButton("Закрыть",null).show();
    }

    private void detail(int index){
        Result r=results.get(index);
        LinearLayout body=a.group(false);body.setPadding(a.dp(16),a.dp(10),a.dp(16),a.dp(10));
        ScrollView scroll=new ScrollView(a);scroll.addView(body);
        Scope scope=new Scope(a);
        scope.db=a.db;scope.r=R;scope.demo=true;
        Engine.Scan scan=new Engine.Scan(new int[512*512],r.scores.length-1);
        r.image.getPixels(scan.pixels,0,512,0,0,512,512);
        System.arraycopy(r.ids,0,scan.ids,0,r.ids.length);
        System.arraycopy(r.personal,0,scan.personal,0,r.personal.length);
        scope.freeze(scan);scope.update(scan,r.meal);
        FrameLayout square=new FrameLayout(a){
            @Override protected void onMeasure(int w,int h){super.onMeasure(w,w);}
        };
        square.addView(scope,-1,-1);body.addView(square,-1,-2);
        a.gap(body,10);
        body.addView(a.text("Верно  ·  "+names(r.hits),16,0xff086442,true));
        body.addView(a.text("Пропущено  ·  "+names(r.missed),16,MainActivity.INK,false));
        body.addView(a.text("Лишнее  ·  "+names(r.extra),16,0xffa34511,false));
        a.gap(body,6);body.addView(a.text(r.file+"  ·  "+r.ms+" мс",14,MainActivity.MUTED,false));
        AlertDialog.Builder dialog=new AlertDialog.Builder(a,theme).setTitle("Фото "+(index+1)+" из "+results.size()).setView(scroll)
            .setNeutralButton("К списку",null);
        if(index>0)dialog.setNegativeButton("Назад",(d,i)->detail(index-1));
        if(index+1<results.size())dialog.setPositiveButton("Далее",(d,i)->detail(index+1));
        dialog.show();
    }
}
