package studio.foodlens;

import android.app.*;
import android.graphics.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.ExecutorService;
import org.json.*;

/** UNIMIB2016 evaluation. Reference circles are never supplied to detection. */
final class TrayDemo {
    private final MainActivity a;
    interface Analyzer{Engine.Scan run(int[] pixels,boolean enabled)throws Exception;}
    private final Analyzer analyze;
    private final List<Tray> trays=new ArrayList<>();
    private final int theme=android.R.style.Theme_Material_Light_Dialog_Alert;
    private volatile boolean cancelled;
    private static class Tray {
        Bitmap picture;
        Tray before;
        boolean adapted;
        long ms;
        final List<String> guesses=new ArrayList<>();
        int matched,count,found,known,hits,extra,missed,manualHits,manualExtra;
        String file;
        final List<String> rows=new ArrayList<>();
    }
    TrayDemo(MainActivity a,Analyzer analyze){this.a=a;this.analyze=analyze;}
    void start(ExecutorService worker,Runnable done){
        AlertDialog loading=new AlertDialog.Builder(a,theme).setTitle("UNIMIB2016")
            .setMessage("Проверяю тарелки…").setNegativeButton("Стоп",(d,i)->cancelled=true)
            .setOnCancelListener(d->cancelled=true).show();
        worker.execute(()->{
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(a.getAssets().open("unimib/plates.json"),"UTF-8"))){
                StringBuilder data=new StringBuilder();String line;
                while((line=reader.readLine())!=null)data.append(line);
                JSONArray ref=new JSONArray(data.toString());
                String config="";
                for(int i=0;i<ref.length()&&!cancelled&&!a.isDestroyed();i++){
                    String msg="Фото "+(i+1)+" из "+ref.length();
                    a.runOnUiThread(()->{if(loading.isShowing())loading.setMessage(msg);});
                    JSONObject record=ref.getJSONObject(i);
                    int[] rgb=MainActivity.square(ImageDecoder.createSource(a.getAssets(),"unimib/"+record.getString("file")));
                    // Alternate the execution order. Both runs receive exactly the same decoded pixels.
                    Engine.Scan first=analyze.run(rgb,i%2==1);
                    Engine.Scan second=analyze.run(rgb,i%2==0);
                    Engine.Scan base=i%2==0?first:second,scan=i%2==0?second:first;
                    if(!base.mode.equals(scan.mode)||base.cutoff!=scan.cutoff||base.nms!=scan.nms||
                            base.multiScale!=scan.multiScale||base.trained!=scan.trained)throw new IOException("Settings changed");
                    String settings=scan.mode+" · "+Math.round(scan.cutoff*100)+"% · IoU "+Math.round(scan.nms*100)+"%"+
                        (scan.multiScale?" · два масштаба":"")+(scan.trained?" · мой классификатор":"");
                    if(i>0&&!config.equals(settings))throw new IOException("Backend changed");
                    config=settings;
                    Tray before=compare(record,base,null);
                    trays.add(compare(record,scan,before));
                }
                String settings=config;
                a.runOnUiThread(()->{
                    if(a.isDestroyed())return;
                    loading.dismiss();
                    if(cancelled)done.run();else report(settings,done);
                });
            }catch(Exception|LinkageError e){
                android.util.Log.e("FoodLens","Tray demo",e);
                a.runOnUiThread(()->{if(!a.isDestroyed()){loading.dismiss();done.run();a.toast("Не удалось открыть примеры");}});
            }
        });
    }

    private static Set<Integer> ids(Meal portion){
        Set<Integer> ids=new TreeSet<>();
        for(Meal.Item i:portion.items)ids.add(i.id==96?95:i.id);
        return ids;
    }
    private String names(Set<Integer> ids){
        List<String> list=new ArrayList<>();
        for(int id:ids)list.add(a.food(id));
        return list.isEmpty()?"нет":String.join(", ",list);
    }
    private static void mark(Canvas canvas,Paint pen,Plate circle,int index,int color){
        float x=circle.x*512,y=circle.y*512,r=circle.r*512;
        pen.setStyle(Paint.Style.STROKE);pen.setColor(color);pen.setStrokeWidth(3);
        canvas.drawCircle(x,y,r,pen);
        if(index<0)return;
        float cy=Math.max(15,y-r+13);
        pen.setStyle(Paint.Style.FILL);canvas.drawCircle(x,cy,14,pen);
        pen.setColor(Color.BLACK);pen.setTextSize(20);pen.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(String.valueOf(index+1),x,cy+7,pen);
    }
    private Tray compare(JSONObject record,Engine.Scan scan,Tray before)throws Exception{
        Tray tray=new Tray();tray.before=before;tray.adapted=scan.tray;tray.ms=scan.ms;
        tray.file=record.getString("file");
        JSONArray ref=record.getJSONArray("plates");
        Plate[] truth=new Plate[ref.length()];
        for(int i=0;i<truth.length;i++){
            JSONObject p=ref.getJSONObject(i);
            truth[i]=new Plate(p.getInt("x")/360f,p.getInt("y")/360f,p.getInt("r")/360f,1);
        }
        int[] pair=PlateMatch.assign(truth,scan.plates);
        boolean[] used=new boolean[scan.plates.length];
        tray.count=truth.length;tray.found=used.length;
        tray.picture=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888);
        tray.picture.setPixels(scan.pixels,0,512,0,0,512,512);
        Canvas canvas=new Canvas(tray.picture);
        // The tint comes from the predicted mask, never from the reference circles.
        int[] overlay=new int[128*128];
        for(int i=0;i<overlay.length;i++){
            int id=scan.ids[i];
            if(id==0)continue;
            boolean edge=i<128||i>=127*128||i%128==0||i%128==127||scan.ids[i-1]!=id||
                scan.ids[i+1]!=id||scan.ids[i-128]!=id||scan.ids[i+128]!=id;
            overlay[i]=(edge?0xe0000000:0x48000000)|(Scope.colors[id%Scope.colors.length]&0x00ffffff);
        }
        Bitmap tint=Bitmap.createBitmap(overlay,128,128,Bitmap.Config.ARGB_8888);
        canvas.drawBitmap(tint,null,new Rect(0,0,512,512),null);tint.recycle();
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setPathEffect(new DashPathEffect(new float[]{7,5},0));
        for(Plate circle:scan.plates)mark(canvas,paint,circle,-1,0xffffffff);
        paint.setPathEffect(null);
        JSONObject log=new JSONObject().put("file",tray.file).put("ms",scan.ms).put("adapted",scan.tray);
        JSONArray detected=new JSONArray(),manual=new JSONArray();
        List<Set<Integer>> predictions=new ArrayList<>();
        for(Plate p:scan.plates){
            Set<Integer> predicted=ids(scan.portion(p.x,p.y,p.r));predictions.add(predicted);
            detected.put(new JSONArray().put(p.x).put(p.y).put(p.r).put(new JSONArray(predicted)));
        }
        for(int i=0;i<truth.length;i++){
            Plate target=truth[i];
            JSONObject entry=ref.getJSONObject(i);
            Set<Integer> labels=new TreeSet<>();
            JSONArray classes=entry.getJSONArray("classes");
            int other=0;
            for(int j=0;j<classes.length();j++){
                int id=classes.getInt(j);
                if(id>0)labels.add(id);else other++;
            }
            tray.known+=labels.size();
            int j=pair[i];
            if(j>=0){used[j]=true;tray.matched++;}
            mark(canvas,paint,target,i,j<0?0xffffb74a:0xff68efbe);
            Set<Integer> guess=j<0?Collections.emptySet():predictions.get(j);
            Set<Integer> ideal=ids(scan.portion(target.x,target.y,target.r));
            manual.put(new JSONArray(ideal));
            Set<Integer> hit=new TreeSet<>(labels);hit.retainAll(guess);
            tray.hits+=hit.size();tray.extra+=guess.size()-hit.size();tray.missed+=labels.size()-hit.size();
            Set<Integer> fixed=new TreeSet<>(labels);fixed.retainAll(ideal);
            tray.manualHits+=fixed.size();tray.manualExtra+=ideal.size()-fixed.size();
            tray.guesses.add(j<0?"тарелка пропущена":names(guess));
            tray.rows.add((i+1)+"   "+entry.getString("title")+
                (before==null?"":"\nДо  ·  "+before.guesses.get(i))+"\nПосле  ·  "+tray.guesses.get(i)+
                "\nПо эталонному кругу  ·  "+names(ideal)+"\nСовпало  ·  "+hit.size()+" из "+labels.size()+
                (other>0?"   ·   вне словаря "+other:""));
        }
        for(int i=0;i<used.length;i++)if(!used[i]){
            tray.extra+=predictions.get(i).size();
            tray.rows.add("Лишний круг  ·  "+names(predictions.get(i)));
        }
        // Only public demo frames. Never log the user's photos or custom product names.
        if(!scan.trained)android.util.Log.i(before==null?"TrayBase":"TrayNew",log.put("auto",detected).put("match",new JSONArray(pair)).put("manual",manual).toString());
        return tray;
    }

    private static String change(int[] values){return values[0]+" → "+values[1];}
    private void report(String settings,Runnable done){
        int total=0,known=0,adapted=0;
        int[] matched=new int[2],falseRims=new int[2],hits=new int[2],extra=new int[2],manual=new int[2],unmatched=new int[2];
        for(Tray t:trays){
            total+=t.count;known+=t.known;
            if(t.adapted)adapted++;
            for(int i=0;i<2;i++){
                Tray v=i==0?t.before:t;
                matched[i]+=v.matched;falseRims[i]+=v.found-v.matched;hits[i]+=v.hits;
                extra[i]+=v.extra;manual[i]+=v.manualHits;unmatched[i]+=v.manualExtra;
            }
        }
        String summary="До → После · UNIMIB на "+adapted+" из "+trays.size()+" фото"+
            "\nТарелки  ·  "+change(matched)+" из "+total+"  ·  лишних "+change(falseRims)+
            "\nПродукты  ·  "+change(hits)+" из "+known+"  ·  лишних "+change(extra)+
            "\nС ручными кругами  ·  "+change(manual)+" из "+known+"  ·  лишних "+change(unmatched);
        LinearLayout body=a.group(false);body.setPadding(a.dp(16),a.dp(10),a.dp(16),a.dp(14));
        ScrollView scroll=new ScrollView(a);scroll.addView(body);
        body.addView(a.text(summary,15,MainActivity.INK,true));a.gap(body,8);
        body.addView(a.text(settings+"\n\nСлева исходная YOLO, справа автоматический выбор с дообучением. Нажмите на фото для разбора. Дополнительные ингредиенты могут отсутствовать в эталоне.",14,MainActivity.MUTED,false));
        for(int i=0;i<trays.size();i++){
            int index=i;
            Tray t=trays.get(i);
            LinearLayout row=a.group(true);
            ImageView image=new ImageView(a);image.setImageBitmap(t.picture);row.addView(image,a.dp(80),a.dp(80));a.gap(row,10);
            row.addView(a.text("Фото "+(i+1)+"   ·   Тарелки "+t.before.matched+" → "+t.matched+"/"+t.count+
                "\nПродукты "+t.before.hits+" → "+t.hits+"/"+t.known,14,MainActivity.INK,false));
            row.setOnClickListener(v->detail(index));body.addView(row,-1,-2);
        }
        body.addView(a.text("UNIMIB2016 © Imaging and Vision Laboratory, 2017. Ciocca, Napoletano, Schettini. DOI 10.1109/JBHI.2016.2636441. Только для исследований и обучения.",12,MainActivity.MUTED,false));
        AlertDialog dialog=new AlertDialog.Builder(a,theme).setTitle("UNIMIB2016 · "+trays.size()+" фото")
            .setView(scroll).setNegativeButton("Закрыть",null).show();
        dialog.setOnDismissListener(d->done.run());
    }
    private void detail(int i){
        Tray t=trays.get(i);
        LinearLayout body=a.group(false);body.setPadding(a.dp(16),0,a.dp(16),a.dp(16));
        ScrollView scroll=new ScrollView(a);scroll.addView(body);
        ImageView image=new ImageView(a);image.setAdjustViewBounds(true);image.setImageBitmap(t.picture);
        body.addView(image,-1,-2);
        TextView caption=a.text("",15,MainActivity.INK,true);
        Runnable after=()->{image.setImageBitmap(t.picture);caption.setText("После · "+(t.adapted?"UNIMIB":"YOLO")+" · "+t.ms+" мс");};
        after.run();body.addView(caption,-1,a.dp(32));
        LinearLayout tabs=a.group(true);
        a.grow(tabs,a.button("До",MainActivity.MINT,MainActivity.INK,()->{
            image.setImageBitmap(t.before.picture);caption.setText("До · YOLO · "+t.before.ms+" мс");
        }),42);
        a.gap(tabs,8);a.grow(tabs,a.button("После",MainActivity.MINT,MainActivity.INK,after),42);
        body.addView(tabs,-1,-2);a.gap(body,8);
        body.addView(a.text("Заливка показывает найденную еду. Зелёный круг — тарелка найдена, оранжевый — пропущена. Белый пунктир — оценка приложения.",14,MainActivity.MUTED,false));
        for(String row:t.rows){a.gap(body,13);body.addView(a.text(row,15,MainActivity.INK,false));}
        a.gap(body,8);body.addView(a.text(t.file,13,MainActivity.MUTED,false));
        AlertDialog.Builder dlg=new AlertDialog.Builder(a,theme).setTitle("Фото "+(i+1)+" из "+trays.size())
            .setView(scroll).setNeutralButton("К списку",null);
        if(i>0)dlg.setNegativeButton("Назад",(d,n)->detail(i-1));
        if(i+1<trays.size())dlg.setPositiveButton("Далее",(d,n)->detail(i+1));
        dlg.show();
    }
}
