package studio.foodlens;

import android.content.*;
import android.graphics.*;
import android.os.*;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** New confirmations only. Durable, idempotent multi-document batches in private storage. */
final class Cloud {
    final boolean configured;
    private final Context app;
    private final SharedPreferences prefs;
    private final File queue,diary;
    private final SharedPreferences session;
    private final ExecutorService disk=Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService net=Executors.newSingleThreadScheduledExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private Firestore server;
    private ScheduledFuture<?> retry;
    private int backoff=15;
    volatile String problem="";
    private static volatile Cloud instance;
    static synchronized Cloud get(Context ctx) {
        if(instance==null)instance=new Cloud(ctx.getApplicationContext());
        return instance;
    }
    private Cloud(Context ctx){
        app=ctx;prefs=ctx.getSharedPreferences("lens",0);
        session=ctx.getSharedPreferences("firebase",0);
        boolean present;
        try(InputStream ignored=ctx.getAssets().open("firebase.json")){present=true;}
        catch(IOException missing){present=false;}
        configured=present;
        diary=new File(ctx.getFilesDir(),"diary");diary.mkdirs();
        queue=new File(ctx.getNoBackupFilesDir(),"pending");queue.mkdirs();
    }
    String account(){return session.getString("email","");}
    boolean disconnected(){return session.contains("owner")&&account().isEmpty();}
    boolean enabled(){return configured&&!disconnected()&&prefs.getBoolean("cloud",true);}
    File[] entries(){
        File[] list=diary.listFiles(f->f.getName().endsWith(".json"));
        if(list==null)return new File[0];
        Arrays.sort(list,Collections.reverseOrder());return list;
    }
    File jpeg(String id){return new File(diary,id+".jpg");}
    void clearDiary(){
        disk.execute(()->{
            File[] files=diary.listFiles();
            if(files!=null)for(File file:files)file.delete();
        });
        prefs.edit().remove("log").apply();
    }
    boolean photos(){return prefs.getBoolean("photos",true);}
    private File[] pending(){
        File[] files=queue.listFiles(f->f.getName().endsWith(".json"));
        return files==null?new File[0]:files;
    }
    String status(){
        return (enabled()?"Включено":"Приостановлено")+" · в очереди "+pending().length+
            (problem.isEmpty()?"":"\n"+problem);
    }
    private Firestore db()throws Exception{
        if(server==null)server=new Firestore(app);
        return server;
    }
    private static String error(Exception e){
        if(e instanceof Firestore.AccountError)return e.getMessage();
        if(e instanceof IOException&&"Firebase HTTP 401".equals(e.getMessage()))return "Сеанс истёк. Войдите в Google ещё раз.";
        String msg=e.getMessage();
        return msg!=null&&msg.startsWith("Firebase HTTP ")?msg:"Нет связи с Firebase";
    }
    private static JSONObject compress(Bitmap bitmap)throws Exception{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        for(int q:new int[]{85,70,50}){
            bytes.reset();
            if(!bitmap.compress(Bitmap.CompressFormat.JPEG,q,bytes))throw new IOException();
            if(bytes.size()<=204800)break;
        }
        if(bytes.size()>204800)throw new IOException();
        return new JSONObject().put("time",System.currentTimeMillis())
            .put("jpeg",Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP));
    }
    private void save(String id,JSONObject docs,int[] rgb){
        disk.execute(()->{
            try{
                if(rgb!=null){
                    Bitmap bitmap=Bitmap.createBitmap(rgb,512,512,Bitmap.Config.ARGB_8888);
                    try{docs.put("photos",compress(bitmap));}finally{bitmap.recycle();}
                }
                if(enabled()){
                    write(new File(queue,id+".json"),docs.toString().getBytes(StandardCharsets.UTF_8));
                    flush();
                }
                if(docs.has("meals")){
                    JSONObject entry=new JSONObject().put("name","meals/"+id)
                        .put("fields",Firestore.fields(docs.getJSONObject("meals")));
                    cache(id,entry,docs.has("photos")?Base64.decode(docs.getJSONObject("photos").getString("jpeg"),Base64.DEFAULT):null);
                }
            }catch(Exception e){problem="Не удалось записать очередь на телефоне";}
        });
    }
    private static void write(File target,byte[] data)throws IOException{
        File tmp=File.createTempFile(".part","",target.getParentFile());
        try{
            Files.write(tmp.toPath(),data);
            Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
        }finally{tmp.delete();}
    }
    private void cache(String id,JSONObject doc,byte[] photo)throws Exception{
        if(photo!=null)write(jpeg(id),photo);
        write(new File(diary,id+".json"),doc.toString().getBytes(StandardCharsets.UTF_8));
    }
    static String value(JSONObject fields,String key){
        JSONObject v=fields.optJSONObject(key);
        if(v==null||v.length()==0)return "";
        return v.optString(v.keys().next());
    }
    // Merge repeated meals by occurrence count. Older local versions only stored text summaries.
    private void mergeLog(List<String> meals){
        List<String> merged=new ArrayList<>(meals);
        Map<String,Integer> counts=new HashMap<>();
        for(String meal:meals)counts.merge(meal,1,Integer::sum);
        for(String local:prefs.getString("log","").split("\n\n")){
            if(local.isEmpty())continue;
            int n=counts.getOrDefault(local,0);
            if(n>0)counts.put(local,n-1);else merged.add(local);
        }
        if(!merged.isEmpty())prefs.edit().putString("log",String.join("\n\n",merged.subList(0,Math.min(100,merged.size())))).apply();
    }
    // Explicit upload only. Older builds stored diary text and training samples independently.
    String archive(Firestore db,Dataset dataset)throws Exception{
        if(account().isEmpty()||!enabled()||!photos())throw new Firestore.AccountError("Включите синхронизацию и фото в настройках.");
        if(pending().length!=0)throw new Firestore.AccountError("Сначала дождитесь отправки очереди.");
        Map<String,Integer> counts=new HashMap<>();
        Map<String,Boolean> samples=new HashMap<>();
        for(String kind:new String[]{"meals","reviews"}){
            String cursor="";
            do{
                JSONObject page=db.scan(kind,cursor);
                JSONArray docs=page.optJSONArray("documents");
                for(int i=0;docs!=null&&i<docs.length();i++){
                    JSONObject doc=docs.getJSONObject(i),fields=doc.getJSONObject("fields");
                    String name=doc.getString("name"),id=name.substring(name.lastIndexOf('/')+1);
                    String summary=value(fields,"summary");
                    if(kind.equals("meals"))counts.merge(summary,1,Integer::sum);
                    else if("true".equals(value(fields,"annotation"))){
                        dataset.hasSample(id,dataset.restoreProducts(value(fields,"custom"),value(fields,"segments")),summary);
                        samples.put(id,"true".equals(value(fields,"photo")));
                    }
                }
                cursor=page.optString("nextPageToken");
            }while(!cursor.isEmpty());
        }
        int saved=0,images=0;
        for(String note:prefs.getString("log","").split("\n\n")){
            if(note.isEmpty())continue;
            int n=counts.getOrDefault(note,0);
            if(n>0){counts.put(note,n-1);continue;}
            long time=System.currentTimeMillis();
            try{time=new java.text.SimpleDateFormat("dd.MM.yyyy  HH:mm",Locale.getDefault()).parse(note).getTime();}
            catch(java.text.ParseException ignored){}
            String id=time+"-"+UUID.randomUUID();
            JSONObject meal=new JSONObject().put("time",time).put("summary",note).put("photo",false);
            db.commit(id,new JSONObject().put("meals",meal));
            cache(id,new JSONObject().put("name","meals/"+id).put("fields",Firestore.fields(meal)),null);
            saved++;
        }
        for(File dir:dataset.entries()){
            File marker=new File(dir,"cloud-id");
            String id=marker.exists()?Dataset.read(marker):dir.getName();
            if(Boolean.TRUE.equals(samples.get(id)))continue;
            if(!id.matches("[0-9]+-[a-fA-F0-9-]+"))throw new IOException("Sample ID");
            JSONObject review=new JSONObject().put("time",dir.lastModified()).put("photo",true)
                .put("summary",Dataset.read(new File(dir,"meal.txt"))).put("annotation",true)
                .put("segments",Dataset.read(new File(dir,"labels.txt")).trim());
            review.put("custom",dataset.definitions(review.getString("segments")));
            Bitmap bmp=BitmapFactory.decodeFile(new File(dir,"frame.png").getPath());
            if(bmp==null)throw new IOException("PNG");
            JSONObject photo;
            try{photo=compress(bmp);}finally{bmp.recycle();}
            if(samples.containsKey(id))db.attachPhoto(id,photo);
            else db.commit(id,new JSONObject().put("reviews",review).put("photos",photo));
            images++;
        }
        return "Добавлено сводок · "+saved+"\nСнимков с разметкой · "+images;
    }
    String restore(Firestore db,Dataset dataset,Consumer<String> progress)throws Exception{
        if(account().isEmpty())throw new Firestore.AccountError("Войдите в Google.");
        List<String> meals=new ArrayList<>();
        int samples=0,photos=0,missing=0;
        Engine cpu=null;
        try{
            for(String kind:new String[]{"meals","reviews"}){
                String cursor="";
                do{
                    JSONObject page=db.scan(kind,cursor);
                    JSONArray docs=page.optJSONArray("documents");
                    for(int i=0;docs!=null&&i<docs.length();i++){
                        JSONObject doc=docs.getJSONObject(i),fields=doc.getJSONObject("fields");
                        String name=doc.getString("name"),id=name.substring(name.lastIndexOf('/')+1);
                        if(!id.matches("[0-9]+-[a-fA-F0-9-]+"))throw new IOException("Document ID");
                        String summary=value(fields,"summary");
                        String labels=dataset.restoreProducts(value(fields,"custom"),value(fields,"segments"));
                        boolean hasPhoto="true".equals(value(fields,"photo"));
                        if(kind.equals("meals")){
                            if(hasPhoto)photos++;
                            byte[] photo=hasPhoto&&!jpeg(id).exists()?db.photo(id):null;
                            cache(id,doc,photo);meals.add(summary);
                        }else if("true".equals(value(fields,"annotation"))){
                            if(!dataset.hasSample(id,labels,summary)){
                                if(!hasPhoto){missing++;continue;}
                                if(cpu==null)cpu=new Engine(app.getAssets().open("meal.onnx"));
                                dataset.importSample(id,labels,summary,db.photo(id),Long.parseLong(value(fields,"time")),cpu);
                            }
                            samples++;
                        }else continue;
                        String msg="Порций · "+meals.size()+"    Фото · "+photos+"\nСнимков с разметкой · "+samples;
                        ui.post(()->progress.accept(msg));
                    }
                    cursor=page.optString("nextPageToken");
                }while(!cursor.isEmpty());
            }
        }finally{
            if(cpu!=null)cpu.close();
            Collections.reverse(meals);
            mergeLog(meals);
        }
        return "Порций · "+meals.size()+"    Фото · "+photos+"\nСнимков с разметкой · "+samples+
            (missing==0?"":"\nБез фото в облаке · "+missing+". Их разметка доступна только в облаке.");
    }
    void flush(){if(enabled())net.execute(this::drain);}
    private void drain(){
        if(!enabled())return;
        if(retry!=null)retry.cancel(false);
        File[] files=pending();Arrays.sort(files);
        try{
            for(File f:files){
                if(!enabled())return;
                JSONObject docs=new JSONObject(new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8));
                String id=f.getName().replace(".json","");
                if(!photos()&&docs.has("photos")){
                    docs.remove("photos");
                    for(String k:new String[]{"meals","reviews"})if(docs.has(k))docs.getJSONObject(k).put("photo",false);
                }
                if(!prefs.getBoolean("metrics",true)&&docs.has("telemetry")){
                    Files.deleteIfExists(f.toPath());continue;
                }
                Firestore store=db();
                if(!enabled())return;
                store.commit(id,docs);
                Files.deleteIfExists(f.toPath());
                backoff=15;problem="";
            }
        }catch(Exception e){
            problem=error(e)+" · повторим позже";
            retry=net.schedule(this::drain,backoff,TimeUnit.SECONDS);
            backoff=Math.min(900,backoff*2);
        }
    }
    interface Query<T>{T run(Firestore db)throws Exception;}
    <T> void request(Query<T> query,Consumer<T> success,Consumer<String> failure){
        net.execute(()->{
            try{
                T result=query.run(db());
                ui.post(()->success.accept(result));
            }catch(Exception e){ui.post(()->failure.accept(error(e)));}
        });
    }
    void delete(String id,Runnable done,Consumer<String> failure){
        request(db->{
            Files.deleteIfExists(new File(queue,id+".json").toPath());
            JSONObject docs=new JSONObject();
            for(String key:new String[]{"meals","photos","reviews","telemetry"})docs.put(key,JSONObject.NULL);
            db.commit(id,docs);return true;
        },v->done.run(),failure);
    }
    static String id(){return System.currentTimeMillis()+"-"+UUID.randomUUID();}
    private static JSONArray items(Meal meal,Meal.Food[] db,double cm)throws JSONException{
        JSONArray result=new JSONArray();
        for(Meal.Item i:meal.items)result.put(new JSONObject().put("id",i.id).put("name",db[i.id].name)
            .put("source",i.source).put("grams",i.weight(db,cm)).put("manual",i.manual>0)
            .put("area",i.fraction).put("confidence",i.score));
        return result;
    }
    private static String changes(Meal shown,Meal confirmed,Meal.Food[] db,double cm){
        List<String> differences=new ArrayList<>();
        Set<Integer> kept=new HashSet<>();
        for(Meal.Item i:confirmed.items){
            kept.add(i.source);
            String name=db[i.id].name;
            if(i.source==0)differences.add("+ "+name+" · "+i.manual+" г");
            else{
                if(i.source!=i.id)differences.add(db[i.source].name+" → "+name);
                if(i.manual>0){
                    int estimate=new Meal.Item(i.id,i.fraction,i.score).weight(db,cm);
                    differences.add(name+" · "+estimate+" → "+i.manual+" г");
                }
            }
        }
        for(Meal.Item i:shown.items)if(!kept.contains(i.id))differences.add("− "+db[i.id].name);
        return String.join("\n",differences);
    }
    Runnable confirmation(String id,Engine.Scan scan,Meal meal,Meal.Food[] foods,double cm,Scope scope,String summary,List<Polygons.Shape> shapes,boolean diary){
        if(scan==null||(!enabled()&&!diary))return ()->{};
        try{
            long t=System.currentTimeMillis();
            boolean review=shapes!=null,photo=photos();
            Meal raw=scan.original(scope.cx,scope.cy,scope.r),shown=scan.portion(scope.cx,scope.cy,scope.r);
            String diff=changes(shown,meal,foods,cm);
            JSONArray prediction=items(raw,foods,cm);
            JSONObject data=new JSONObject().put("time",t).put("summary",summary).put("photo",photo)
                .put("plateCount",scope.plates.length).put("plateIndex",scope.active+1)
                .put("diameterCm",cm).put("cx",scope.cx).put("cy",scope.cy).put("radius",scope.r)
                .put("plateFound",scope.found).put("personalized",scan.trained)
                .put("yolo",prediction).put("shown",items(shown,foods,cm)).put(diary?"confirmed":"portionBeforeAnnotation",items(meal,foods,cm))
                .put("mode",scan.mode).put("multiScale",scan.multiScale).put("threshold",scan.cutoff).put("nms",scan.nms).put("limit",scan.maxObjects)
                .put("ms",scan.ms).put("inference",scan.infer).put("model",scan.model());
            JSONObject docs=new JSONObject();
            JSONObject defs=new JSONObject();
            for(Meal portion:new Meal[]{shown,meal})for(Meal.Item item:portion.items)
                if(foods[item.id].key!=null)defs.put(String.valueOf(item.id),foods[item.id].row());
            if(review){
                List<String> lines=new ArrayList<>(),labels=new ArrayList<>();
                for(Polygons.Shape shape:shapes){
                    lines.add(shape.row());labels.add(foods[shape.id].name);
                    if(foods[shape.id].key!=null)defs.put(String.valueOf(shape.id),foods[shape.id].row());
                }
                data.put("segments",String.join("\n",lines));
                diff+=(diff.isEmpty()?"":"\n")+"Разметка · "+String.join(", ",labels);
            }
            if(defs.length()>0)data.put("custom",defs);
            if(diary){
                double[] totals=meal.totals(foods,cm);
                String[] keys={"kcal","protein","fat","carbs","grams"};
                for(int i=0;i<keys.length;i++)if(Double.isFinite(totals[i]))data.put(keys[i],totals[i]);
                docs.put("meals",data);
            }
            data.put("changes",diff).put("annotation",review);
            if(!diff.isEmpty())docs.put("reviews",data);
            float cx=scope.cx,cy=scope.cy,r=scope.r;
            return ()->{
                if(review)try{
                    Review d=new Review(scan.forPlate(scan.raw,cx,cy,r),shapes,cx,cy,r);
                    data.put("maskIoU",d.iou()).put("missingPixels",d.missing).put("extraPixels",d.extra)
                        .put("wrongClassPixels",d.wrong).put("difference",Base64.encodeToString(d.difference,Base64.NO_WRAP));
                }catch(JSONException e){problem="Не удалось сравнить разметку";}
                save(id,docs,photo?scan.pixels:null);
            };
        }catch(JSONException e){problem="Не удалось подготовить запись";return ()->{};}
    }
    // Anonymous latency aggregates only. The live stream never enters the queue.
    private String mode,model;
    private boolean multiScale;
    private int frames;
    private long since,total;
    private double inference;
    void sample(Engine.Scan scan){
        if(!enabled()||!prefs.getBoolean("metrics",true)){frames=0;return;}
        if(frames>0&&(!scan.mode.equals(mode)||!scan.model().equals(model)||scan.multiScale!=multiScale))finish();
        if(frames==0){model=scan.model();multiScale=scan.multiScale;since=SystemClock.elapsedRealtime();mode=scan.mode;inference=0;total=0;}
        frames++;total+=scan.ms;inference+=scan.infer;
        if(SystemClock.elapsedRealtime()-since>=60000)finish();
    }
    void finish(){
        if(frames>=5&&enabled()&&prefs.getBoolean("metrics",true))try{
            JSONObject stats=new JSONObject().put("time",System.currentTimeMillis()).put("mode",mode)
                .put("multiScale",multiScale).put("frames",frames).put("ms",(double)total/frames).put("inference",inference/frames)
                .put("version","0.10.0").put("model",model);
            save(id(),new JSONObject().put("telemetry",stats),null);
        }catch(JSONException e){problem="Ошибка статистики";}
        frames=0;
    }
}
