package studio.foodlens;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.*;
import java.text.SimpleDateFormat;

import io.flutter.embedding.android.FlutterActivity;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.*;
import io.flutter.plugin.platform.*;

public class MainActivity extends FlutterActivity {
    private MethodChannel channel;
    // Explicit entry point for repeatable comparison on the bundled, public demo only.
    private static final String COMPARE="studio.foodlens.COMPARE_TRAYS";
    private boolean compareOnStart;
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(!COMPARE.equals(intent.getAction())||loading||training||frozen)return;
        if(ready)trays();else compareOnStart=true;
    }
    @Override public void configureFlutterEngine(FlutterEngine flutter){
        super.configureFlutterEngine(flutter);
        channel=new MethodChannel(flutter.getDartExecutor().getBinaryMessenger(),"foodlens");
        flutter.getPlatformViewsController().getRegistry().registerViewFactory("foodlens/sensor",
            new PlatformViewFactory(StandardMessageCodec.INSTANCE){
            public PlatformView create(Context c,int id,Object args){
                return new PlatformView(){
                    public View getView(){return stage;}
                    public void dispose(){stop();}
                };
            }
        });
        channel.setMethodCallHandler((call,result)->{
            if(call.method.equals("sync")){refresh();result.success(null);return;}
            if(call.method.equals("video")){videoOptions();result.success(null);return;}
            if(!ready||loading){result.success(null);return;}
            switch(call.method){
                case "backend":
                    int index=((Number)call.arguments).intValue();
                    if(!training&&index>=0&&index<MODES.length&&index!=selected()){
                        stop();prefs.edit().putInt("backend",index).apply();initialize();
                    }
                    break;
                case "cloud":case "photos":case "metrics":
                    prefs.edit().putBoolean(call.method,((Number)call.arguments).intValue()==1).apply();
                    if(call.method.equals("cloud"))cloud.flush();
                    break;
                case "play":if(frozen)cancelFrame();else if(live)freeze();else resumeCamera();break;
                case "capture":capture();break;
                case "shots":showShots();break;
                case "photo":if(!frozen)sources();else annotate();break;
                case "nextPlate":nextPlate();break;
                case "scene":showScene();break;
                case "overview":if(frozen&&scan!=null)scope.scene=scan.objects();break;
                case "details":ingredients();break;
                case "diary":if(frozen)save();else history();break;
                case "library":library();break;
                case "help":help();break;
                case "trays":case "multiScale":case "personalEnabled":case "auto":case "masks":case "names":case "confidence":case "timing":
                    String key=call.method.equals("personalEnabled")?"personal":call.method;
                    prefs.edit().putBoolean(key,((Number)call.arguments).intValue()==1).apply();
                    apply();
                    if(frozen&&key.equals("auto")&&scope.plates.length<2){align();recalculate();}
                    break;
                case "alpha":case "objects":case "limitFps":
                    prefs.edit().putInt(call.method.equals("limitFps")?"fps":call.method,((Number)call.arguments).intValue()).apply();
                    apply();break;
                case "reset":
                    SharedPreferences.Editor ed=prefs.edit();
                    for(String k:new String[]{"auto","multiScale","trays","personal","masks","names","confidence","timing","threshold","iou","objects","fps","alpha","zoom"})ed.remove(k);
                    ed.apply();apply();camera.zoom(100);break;
                case "diameter":diameter();break;
                case "torch":torch=!torch;try{camera.light(torch);}catch(Exception e){torch=false;}break;
                case "zoom":case "threshold":case "iou":
                    int v=((Number)call.arguments).intValue();
                    prefs.edit().putInt(call.method,v).apply();apply();
                    if(call.method.equals("zoom"))camera.zoom(v);
                    break;
                default:result.notImplemented();return;
            }
            refresh();result.success(null);
        });
    }
    static final int INK=0xff15151a, MUTED=0xff55555c, BG=0xfff4f6ef, MINT=0xffededf2,
        LIME=0xffc7fa7e, WHITE=Color.WHITE, DARK=0xff102f28;
    private SharedPreferences prefs;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LiveCamera camera=new LiveCamera();
    private volatile Engine engine;
    private Cloud cloud;
    private static final String[] MODES={"gpu32","gpu","onnx"};
    private volatile String mode="onnx";
    private int selected(){
        return opt("backend",Build.MODEL.equals("Pixel 6 Pro")?0:2);
    }
    private void prepare(String choice)throws Exception{
        if(engine!=null)engine.close();
        engine=null;
        mode=choice;
        engine=mode.equals("onnx")?new Engine(getAssets().open("meal.onnx")):new Engine(new Lite(this,mode));
        engine.trayHead=new TrayHead(getAssets().open("trays.onnx"));
        if(dataset.model.exists())try{engine.head=Personal.read(dataset.model,dataset.labels());}catch(IOException ignored){}
        configure(engine);
    }
    private void fallback(Throwable error)throws Exception{
        android.util.Log.w("FoodLens","GPU unavailable",error);
        prefs.edit().putInt("backend",2).apply();
        prepare("onnx");
        runOnUiThread(()->toast("GPU недоступен. Включён процессор."));
    }
    private Engine.Scan analyze(int[] pixels,boolean rim)throws Exception{
        return analyze(pixels,rim,engine.traysEnabled);
    }
    private Engine.Scan analyze(int[] pixels,boolean rim,boolean trays)throws Exception{
        Engine.Scan s;
        try{s=engine.run(pixels,rim,trays);}
        catch(Exception|LinkageError e){
            if(mode.equals("onnx"))throw e;
            fallback(e);s=engine.run(pixels,rim,trays);
        }
        s.mode=mode;return s;
    }
    private void initialize(){
        ready=false;
        worker.execute(()->{
            try{
                String requested=MODES[selected()];
                try{prepare(requested);}catch(Exception|LinkageError e){
                    if(requested.equals("onnx"))throw e;
                    fallback(e);
                }
                int[] black=new int[Engine.N*Engine.N];
                long cold=analyze(black,false).ms;
                Engine.Scan warm=analyze(black,false);
                android.util.Log.i("FoodLens","YOLO ready. "+mode+" cold / total / model ms "+cold+" / "+warm.ms+" / "+warm.infer);
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    ready=true;apply();refresh();
                    if(compareOnStart){compareOnStart=false;trays();}else start();
                });
            }catch(Exception|LinkageError e){fail(e);}
        });
    }
    Meal.Food[] db;
    private Meal meal=new Meal();
    private final RecognitionHistory history=new RecognitionHistory();
    private Engine.Scan scan;
    private boolean ready,live,active,busy,loading,frozen;
    private int epoch;
    private double cm;
    private long next;
    private TextureView preview;
    private Scope scope;

    private FrameLayout stage;
    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    GradientDrawable bg(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    LinearLayout group(boolean horizontal){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setIncludeFontPadding(false);
        t.setTypeface(Typeface.create("sans-serif"+(bold?"-medium":""),Typeface.NORMAL));return t;
    }
    TextView button(String s,int color,int ink,Runnable action){
        TextView t=text(s,15,ink,true);t.setGravity(Gravity.CENTER);
        t.setBackground(bg(color,26));t.setPadding(dp(13),0,dp(13),0);t.setOnClickListener(v->action.run());return t;
    }
    void gap(LinearLayout l,int n){l.addView(new Space(this),dp(n),dp(n));}
    void grow(LinearLayout l,View v,int h){l.addView(v,new LinearLayout.LayoutParams(0,dp(h),1));}
    void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("lens",0);cm=prefs.getInt("plate",260)/10.;

        try{db=Meal.load(getAssets().open("foods.tsv"));}catch(Exception e){throw new IllegalStateException(e);}
        cloud=Cloud.get(this);
        setup();
        compareOnStart=COMPARE.equals(getIntent().getAction());
        initialize();
        if(cloud.configured&&!compareOnStart&&!prefs.getBoolean("googleIntro",false)&&cloud.account().isEmpty()){
            prefs.edit().putBoolean("googleIntro",true).apply();
            new CloudView(this,cloud).account();
        }
    }
    Dataset dataset;
    private double fps;
    private long previous;
    private Plate tracked;
    private volatile boolean automatic;
    private boolean showStats,torch;
    private int refreshMs;
    int opt(String name,int base){return prefs.getInt(name,base);}
    boolean flag(String name){return prefs.getBoolean(name,true);}
    void apply(){
        automatic=flag("auto");showStats=flag("timing");
        refreshMs=1000/opt("fps",7);
        scope.names=flag("names");scope.masks=flag("masks");scope.confidence=flag("confidence");
        scope.opacity=opt("alpha",25)*255/100;
        Engine current=engine;
        if(current!=null)configure(current);
    }
    private boolean multiScale(){
        return prefs.getBoolean("multiScale",Build.MODEL.equals("Pixel 6 Pro")&&selected()==0);
    }
    private void configure(Engine engine){
            engine.traysEnabled=flag("trays");
        engine.multiScale=multiScale();
            engine.personalized=flag("personal");engine.threshold=opt("threshold",39)/100f;
            engine.iou=opt("iou",50)/100f;engine.limit=opt("objects",48);
    }
    void align(){
        if(scan==null)return;
        scope.plates=automatic?scan.plates.clone():new Plate[0];
        scope.active=0;
        double best=Double.MAX_VALUE;
        for(int i=0;i<scope.plates.length;i++){
            Plate q=scope.plates[i];
            double d=Math.hypot(q.x-.5,q.y-.5);
            if(d<best-.03){best=d;scope.active=i;}
        }
        Plate p=scope.plates.length>0?scope.plates[scope.active]:null;
        tracked=p==null?null:p.blend(tracked);
        scope.found=tracked!=null;
        if(tracked!=null){scope.cx=tracked.x;scope.cy=tracked.y;scope.r=tracked.r;}
        else{scope.cx=scope.cy=.5f;scope.r=.45f*(scan.previewAspect>0?scan.previewAspect:1f);}
    }
    void setup(){
        dataset=new Dataset(getFilesDir());
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
            getWindow().getInsetsController().setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }else getWindow().getDecorView().setSystemUiVisibility(0x504);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        stage=new FrameLayout(this);
        stage.setBackgroundColor(0xff111115);
        preview=new TextureView(this);stage.addView(preview,-1,-1);
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
            public void onSurfaceTextureAvailable(SurfaceTexture s,int w,int h){start();}
            public void onSurfaceTextureSizeChanged(SurfaceTexture s,int w,int h){if(live){stop();start();}}
            public boolean onSurfaceTextureDestroyed(SurfaceTexture s){stop();return true;}
            public void onSurfaceTextureUpdated(SurfaceTexture s){}
        });
        scope=new Scope(this);scope.db=db;stage.addView(scope,-1,-1);scope.moved=()->{scope.scene=null;recalculate();};
        scope.select=this::choosePlate;
        apply();
        refresh();
    }
    private static final class Draft {
        Meal meal;
        Set<Integer> removed;
        double cm;
    }
    private final Map<Integer,Draft> drafts=new HashMap<>();
    private final Set<Integer> saved=new HashSet<>();
    private void choosePlate(int index){
        if(loading||scan==null||index<0||index>=scope.plates.length||scope.plates.length<2)return;
        if(!frozen)freeze();
        if(saved.contains(index)){toast("Эта тарелка уже в дневнике");return;}
        scope.scene=null;
        if(index==scope.active){refresh();return;}
        Draft current=new Draft();
        current.meal=meal;current.removed=new HashSet<>(removed);current.cm=cm;
        drafts.put(scope.active,current);
        scope.plates[scope.active]=new Plate(scope.cx,scope.cy,scope.r,scope.found?1:0);
        scope.active=index;tracked=scope.plates[index];
        scope.cx=tracked.x;scope.cy=tracked.y;scope.r=tracked.r;scope.found=tracked.quality>0;
        Draft next=drafts.get(index);
        removed.clear();
        if(next==null){
            meal=scan.portion(scope.cx,scope.cy,scope.r);
            cm=opt("plate",260)/10.;
        }else{
            meal=next.meal;cm=next.cm;removed.addAll(next.removed);
        }
        refresh();
    }
    private void nextPlate(){
        for(int offset=1;offset<scope.plates.length;offset++){
            int i=(scope.active+offset)%scope.plates.length;
            if(!saved.contains(i)){choosePlate(i);return;}
        }
    }
    void cancelFrame(){frozen=false;clear();refresh();start();}
    private String location(Engine.Scan.ObjectMask object){
        if(scope.plates.length==0)return "";
        int plate=object.plate(scope.plates);
        return plate<0?"Вне тарелок":"№ "+(plate+1);
    }
    private void showScene(){
        if(scan==null||scope.scene==null||scope.scene.isEmpty()){ingredients();return;}
        if(!frozen)freeze();
        List<Engine.Scan.ObjectMask> objects=scope.scene;
        String[] list=new String[objects.size()];
        for(int i=0;i<list.length;i++){
            Engine.Scan.ObjectMask object=objects.get(i);
            list[i]=db[object.id].name+"    "+location(object);
        }
        new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("В кадре · "+objects.size()).setItems(list,(d,i)->{
                Engine.Scan.ObjectMask object=objects.get(i);
                int plate=object.plate(scope.plates);
                if(plate>=0){
                    if(saved.contains(plate)){toast("Эта тарелка уже в дневнике");return;}
                    if(scope.plates.length>1)choosePlate(plate);
                }else if(scope.plates.length==0){
                    scope.cx=object.cx();scope.cy=object.cy();
                    scope.r=Math.max(.06f,(float)Math.sqrt(object.count/Math.PI)*1.5f/128);
                    scope.scene=null;recalculate();
                    toast("Уточните границы и вес вручную");
                    return;
                }else{
                    toast("Этот продукт вне тарелок. Для правки откройте разметку.");
                    return;
                }
                ingredients();
            }).setPositiveButton("Состав порции",(d,i)->ingredients()).setNegativeButton("Назад",null).show();
    }
    void ingredients(){
        if(scan==null){help();return;}
        if(!frozen)freeze();
        scope.scene=null;refresh();
        AlertDialog.Builder b=new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert).setTitle("Состав порции");
        String[] list=new String[meal.items.size()+2];
        for(int i=0;i<meal.items.size();i++){
            Meal.Item a=meal.items.get(i);
            list[i]=db[a.id].name+"    "+a.weight(db,cm)+" г"+(a.manual>0?"  ·  вручную":"");
        }
        list[list.length-2]="+ Добавить продукт";
        list[list.length-1]="+ Свой продукт";
        b.setItems(list,(d,i)->{if(i==meal.items.size()+1)new ProductPicker(this,id->addItem(id,db[id].serving)).create("");else if(i==meal.items.size())pick(null);else edit(meal.items.get(i));}).setNegativeButton("Готово",null).show();
    }
    String num(double x){if(!Double.isFinite(x))return "—";return String.format(Locale.US,"%.1f",x).replaceAll("\\.0$","").replace('.',',');}
    void refresh(){
        if(scope==null||isDestroyed())return;
        db=dataset.catalog(db);scope.db=db;
        scope.diameter=cm;scope.update(scan,meal);
        Map<String,Object> info=new HashMap<>();
        info.put("backend",selected());info.put("device",mode.equals("onnx")?"CPU":mode.equals("gpu")?"GPU 16":"GPU 32");
        for(String key:new String[]{"cloud","photos","metrics"})info.put(key,flag(key));
        info.put("configured",cloud.configured);
        info.put("connected",cloud.configured&&!cloud.disconnected());
        info.put("ready",ready);info.put("live",live);info.put("loading",loading);
        if(video!=null){info.put("video",video.timer());info.put("mic",video.mic);}
        info.put("captured",activeShot!=null);
        info.put("frozen",frozen);info.put("found",scope.found);info.put("auto",automatic);
        info.put("multiScale",multiScale());
        info.put("trays",flag("trays"));info.put("trayActive",scan!=null&&scan.tray);
        info.put("personalEnabled",flag("personal"));info.put("timing",showStats);
        info.put("masks",scope.masks);info.put("names",scope.names);info.put("confidence",scope.confidence);
        info.put("alpha",opt("alpha",25));info.put("limitFps",opt("fps",7));info.put("objects",opt("objects",48));
        Engine current=engine;info.put("personal",ready&&current!=null&&current.personalized&&current.head!=null);
        info.put("fps",showStats&&live?fps:0.0);
        info.put("ms",showStats&&scan!=null?scan.ms:0);
        if(scan!=null&&showStats){
            info.put("pre",scan.pre);info.put("inference",scan.infer);info.put("post",scan.post);
        }
        info.put("diameter",num(cm));info.put("zoom",opt("zoom",100));
        info.put("threshold",opt("threshold",39));info.put("iou",opt("iou",50));info.put("torch",torch);
        double[] totals=meal.totals(db,cm);
        info.put("kcal",Double.isFinite(totals[0])?Math.round(totals[0]):null);info.put("weight",Math.round(totals[4]));
        info.put("count",meal.items.size());
        info.put("plates",scope.plates.length);info.put("plateIndex",scope.active+1);
        info.put("remaining",scope.plates.length-saved.size());
        info.put("held",history.held);info.put("checking",live&&history.checking);
        List<Map<String,Object>> products=new ArrayList<>();
        info.put("scene",scope.scene!=null);
        if(scope.scene!=null){
            for(Engine.Scan.ObjectMask object:scope.scene){
                Map<String,Object> row=new HashMap<>();
                row.put("name",db[object.id].name);row.put("color",scope.color(products.size()));
                String label=location(object);
                if(scope.confidence)label+="  "+Math.round(object.confidence*100)+"%";
                row.put("label",label);products.add(row);
            }
        }else for(int i=0;i<meal.items.size();i++){
            Meal.Item item=meal.items.get(i);
            Map<String,Object> row=new HashMap<>();
            row.put("name",db[item.id].name);row.put("grams",item.weight(db,cm));
            row.put("color",scope.color(i));
            if(item.source==0||item.source!=item.id)row.put("label","вручную");
            else if(scan!=null&&scan.personal[item.id])row.put("label","моё");
            else if(scope.confidence)row.put("label",Math.round(100*item.score)+"%");
            products.add(row);
        }
        info.put("products",products);
        for(int i=1;i<=3;i++)info.put("m"+i,num(totals[i]));
        channel.invokeMethod("frame",info);
    }
    private Meal sceneClasses=new Meal();
    private void liveFrame(Engine.Scan nextFrame,long now){
        Engine.Scan old=scan;Meal prior=meal;
        float x=scope.cx,y=scope.cy,r=scope.r;
        Plate rim=tracked;Plate[] original=scope.plates;int selected=scope.active;
        scan=nextFrame;align();
        List<Engine.Scan.ObjectMask> objects=scan.objects();
        Meal nextClasses=new Meal();
        Set<Integer> labels=new HashSet<>();
        for(Engine.Scan.ObjectMask m:objects)if(labels.add(m.id))
            nextClasses.items.add(new Meal.Item(m.id,0,scan.scores[m.id]));
        if(history.retain(old,sceneClasses,scan,nextClasses,now)){
            scan=old;tracked=rim;scope.found=rim!=null;scope.plates=original;scope.active=selected;
            scope.cx=x;scope.cy=y;scope.r=r;
        }else{
            labels.clear();
            for(Meal.Item item:nextClasses.items)labels.add(item.id);
            objects.removeIf(m->!labels.contains(m.id));
            scope.scene=objects;sceneClasses=nextClasses;
            meal=scan.portion(scope.cx,scope.cy,scope.r);
            meal.items.removeIf(item->!labels.contains(item.id));
            for(Meal.Item item:meal.items)for(Meal.Item previous:prior.items)
                if(item.id==previous.id&&rim!=null&&tracked!=null&&Math.hypot(rim.x-tracked.x,rim.y-tracked.y)<.04)
                    item.fraction=.65*previous.fraction+.35*item.fraction;
        }
        refresh();
    }
    void recalculate(){
        if(scan==null)return;
        Meal updated=scan.portion(scope.cx,scope.cy,scope.r);
        Set<Integer> sources=new HashSet<>();
        for(Meal.Item a:updated.items){
            sources.add(a.source);
            for(Meal.Item old:meal.items)if(old.source==a.source){
                a.id=old.id;a.manual=old.manual;
            }
        }
        updated.items.removeIf(a->removed.contains(a.source));
        for(Meal.Item a:meal.items)
            if(!sources.contains(a.source)&&a.manual>0)updated.items.add(a);
        meal=updated;refresh();
    }
    final Set<Integer> removed=new HashSet<>();
    void clear(){
        activeShot=null;drafts.clear();saved.clear();cm=opt("plate",260)/10.;
        sceneClasses=new Meal();scope.scene=null;history.reset();removed.clear();scan=null;meal=new Meal();scope.reset();next=0;tracked=null;fps=0;previous=0;
    }
    void freeze(){
        if(scan==null)return;
        stop();frozen=true;scope.freeze(scan);refresh();
    }
    void resumeCamera(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.CAMERA},5);return;
        }
        frozen=false;clear();start();refresh();
    }
    private ClipRecorder video;
    private int requestedMode=-1;
    private boolean requestedMic,awaitingVideoPermission;
    private final Runnable videoTimer=new Runnable(){
        public void run(){
            if(video==null)return;
            refresh();stage.postDelayed(this,1000);
        }
    };
    private void videoOptions(){
        if(video!=null){endVideo();return;}
        if(!ready||loading||training)return;
        AlertDialog.Builder b=new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert);
        LinearLayout panel=group(false);panel.setPadding(dp(20),dp(10),dp(20),0);
        RadioGroup choices=new RadioGroup(b.getContext());
        String[] names={"Интерфейс FoodLens","Камера с разметкой","Чистая камера"};
        for(int i=0;i<names.length;i++){
            RadioButton row=new RadioButton(b.getContext());row.setId(100+i);row.setText(names[i]);
            row.setMinHeight(dp(48));row.setEnabled(live||i==0);choices.addView(row);
        }
        choices.check(100+(live?opt("videoMode",0):0));panel.addView(choices);
        Switch mic=new Switch(b.getContext());mic.setText("Микрофон");mic.setMinHeight(dp(52));panel.addView(mic,-1,-2);
        panel.addView(text("Видео останется на телефоне. При выходе из приложения запись завершится.",14,MUTED,false));
        b.setTitle("Запись видео").setView(panel).setNegativeButton("Отмена",null)
            .setPositiveButton("Записать",(d,i)->{
                requestedMode=choices.getCheckedRadioButtonId()-100;requestedMic=mic.isChecked();
                ArrayList<String> permissions=new ArrayList<>();
                if(requestedMic&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
                    permissions.add(Manifest.permission.RECORD_AUDIO);
                if(Build.VERSION.SDK_INT<29&&checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED)
                    permissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
                if(permissions.isEmpty())beginVideo();
                else{
                    awaitingVideoPermission=true;
                    requestPermissions(permissions.toArray(new String[0]),51);
                }
            }).show();
    }
    private void beginVideo(){
        if(awaitingVideoPermission||requestedMode<0||!active||video!=null)return;
        int choice=requestedMode;requestedMode=-1;
        if(choice!=ClipRecorder.INTERFACE&&!live){toast("Сначала включите камеру");return;}
        video=new ClipRecorder(this,preview,scope,choice,requestedMic,this::endVideo);
        try{
            video.start();stage.setKeepScreenOn(true);
            prefs.edit().putInt("videoMode",choice).apply();videoTimer.run();
        }catch(Exception e){
            android.util.Log.e("FoodLens","Video start",e);
            video.stop();video=null;toast("Не удалось начать запись. Проверьте разрешения и свободное место.");
        }
    }
    private void endVideo(){
        if(video==null)return;
        ClipRecorder current=video;video=null;
        stage.removeCallbacks(videoTimer);stage.setKeepScreenOn(false);
        boolean saved=current.stop();
        toast(saved?(Build.VERSION.SDK_INT>=29?"Видео сохранено · Movies/FoodLens":"Видео сохранено в галерее"):"Видео не сохранено");
        refresh();
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] result){
        super.onRequestPermissionsResult(code,p,result);
        if(code==51){
            awaitingVideoPermission=false;
            if(result.length==0||Arrays.stream(result).anyMatch(v->v!=PackageManager.PERMISSION_GRANTED)){
                requestedMode=-1;toast("Нет разрешения на запись. Можно выбрать видео без микрофона.");
            }else beginVideo();
            return;
        }
        if(code==5&&result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED)resumeCamera();
        else toast("Нет доступа к камере. Можно открыть фото.");
    }
    @Override protected void onResume(){super.onResume();cloud.flush();active=true;start();beginVideo();}
    @Override protected void onPause(){active=false;endVideo();stop();super.onPause();}
    @Override protected void onDestroy(){
        worker.execute(()->{try{if(engine!=null)engine.close();}catch(Exception ignored){}});worker.shutdown();super.onDestroy();
    }
    private ShotStore shots(){return new ShotStore(new File(getFilesDir(),"captures"));}
    private File activeShot;
    private boolean shutter;

    private void capture(){
        if(frozen){
            if(activeShot==null)persist();else annotate();
            return;
        }
        if(!live){resumeCamera();return;}
        shutter=true;loading=true;refresh();
        int token=epoch;
        stage.postDelayed(()->{
            if(token==epoch&&shutter){
                shutter=loading=false;refresh();toast("Камера не вернула кадр. Повторите снимок.");
            }
        },3000);
    }
    private void persist(){
        Engine.Scan frame=scan;
        if(frame==null)return;
        loading=true;refresh();
        worker.execute(()->{
            try{
                File dir=shots().save(frame);
                runOnUiThread(()->{
                    loading=false;activeShot=dir;refresh();
                    toast("Сохранено в «Мои снимки» · Для правки нажмите «Разметка»");
                });
            }catch(IOException e){runOnUiThread(()->{
                loading=false;refresh();toast("Снимок не сохранён. Проверьте свободное место.");
            });}
        });
    }
    private void showShots(){
        File[] items=shots().entries();
        if(items.length==0){toast("Здесь появятся снимки с кнопки камеры");return;}
        SimpleDateFormat fmt=new SimpleDateFormat("dd MMM yyyy · HH:mm:ss",new Locale("ru"));
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return items.length;}
            public Object getItem(int i){return items[i];}
            public long getItemId(int i){return i;}
            public View getView(int i,View unused,ViewGroup parent){
                LinearLayout row=group(true);row.setPadding(dp(16),dp(6),dp(12),dp(6));
                ImageView thumb=new ImageView(MainActivity.this);
                BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=4;
                thumb.setImageBitmap(BitmapFactory.decodeFile(ShotStore.image(items[i]).getPath(),options));
                row.addView(thumb,dp(60),dp(60));
                String[] edits=items[i].list((d,n)->n.startsWith("corrected-"));
                TextView label=text(fmt.format(new Date(ShotStore.image(items[i]).lastModified()))+
                    (edits!=null&&edits.length>0?"\nЕсть правки":"\nИсходный результат"),15,INK,false);
                label.setPadding(dp(14),0,0,0);grow(row,label,60);return row;
            }
        };
        new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Мои снимки · "+items.length).setAdapter(adapter,(d,i)->{
                File dir=items[i];
                new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setTitle("Снимок на телефоне")
                    .setItems(new String[]{"Открыть с разметкой","Удалить снимок"},(x,k)->{
                        if(k==0){openShot(dir);return;}
                        new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert)
                            .setMessage("Удалить этот снимок с телефона? Подтверждённые примеры и записи дневника сохранятся.")
                            .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(y,m)->{
                                try{Dataset.remove(dir);if(dir.equals(activeShot))cancelFrame();}
                                catch(IOException e){toast("Не удалось удалить снимок");}
                            }).show();
                    }).setNegativeButton("Назад",(x,k)->showShots()).show();
            }).setNegativeButton("Закрыть",null).show();
    }
    private void openShot(File dir){
        stop();loading=true;refresh();
        worker.execute(()->{
            try{
                Engine.Scan frame=ShotStore.read(dir,dataset.labels());
                runOnUiThread(()->{
                    clear();activeShot=dir;scan=frame;loading=false;frozen=true;
                    scope.freeze(frame);scope.scene=frame.objects();align();recalculate();
                    toast("Исходный результат · Правки в разделе «Разметка»");
                });
            }catch(Exception e){runOnUiThread(()->{loading=false;refresh();start();toast("Не удалось открыть снимок");});}
        });
    }
    private File correction(){
        return activeShot==null?null:ShotStore.labels(activeShot,scope.plates.length==0?-1:scope.active);
    }
    void stop(){if(video!=null&&video.mode!=ClipRecorder.INTERFACE)endVideo();if(shutter)shutter=loading=false;if(cloud!=null)cloud.finish();epoch++;camera.close();live=false;}
    void start(){
        if(preview==null||!active||!ready||training||frozen||loading||live||!preview.isAvailable()||
            checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;
        try{
            clear();live=true;camera.open(preview,this::frame);if(torch)camera.light(true);camera.zoom(opt("zoom",100));refresh();
        }catch(Exception e){stop();refresh();fail(e);}
    }
    final Plate.Detector detector=new Plate.Detector();
    void frame(byte[] bytes,int w,int h,int angle){
        long now=SystemClock.elapsedRealtime();
        if(!live||busy||(!shutter&&next>now))return;
        // The shutter takes the next camera buffer, bypassing temporal hold and the FPS limit.
        boolean capture=shutter;shutter=false;
        busy=true;next=now+refreshMs;
        int token=epoch;float aspect=Math.min(1f,(float)stage.getWidth()/stage.getHeight());
        byte[] frame=bytes.clone();
        worker.execute(()->{
            try{
                long begin=SystemClock.elapsedRealtime();
                int[] rgb=CameraInput.full(frame,w,h,angle,aspect);
                long converted=SystemClock.elapsedRealtime();
                Engine.Scan s=analyze(rgb,false);
                s.pre+=converted-begin;
                s.camera=true;
                if(automatic||capture)s.setRims(detector.all(rgb,!capture,aspect));
                s.portrait(aspect);
                s.ms=SystemClock.elapsedRealtime()-begin;
                s.post=Math.max(0,s.ms-s.pre-s.infer);
                runOnUiThread(()->{
                    busy=false;
                    if(capture){
                        loading=false;
                        if(!live||token!=epoch){refresh();start();return;}
                        stop();clear();scan=s;frozen=true;scope.freeze(s);scope.scene=s.objects();align();recalculate();persist();
                        return;
                    }
                    if(live&&token==epoch){long end=SystemClock.elapsedRealtime();
                        if(previous>0){double v=1000./Math.max(1,end-previous);fps=fps==0?v:fps*.75+.25*v;}
                        previous=end;cloud.sample(s);liveFrame(s,end);}
                });
            }catch(Exception e){runOnUiThread(()->{busy=false;if(capture)loading=false;if(token==epoch){stop();refresh();fail(e);}else if(capture){refresh();start();}});}
        });
    }
    void fail(Throwable e){
        android.util.Log.e("FoodLens","Processing failed",e);
        runOnUiThread(()->{if(!isDestroyed())toast("Не удалось запустить анализ. "+e.getClass().getSimpleName());});
    }
    void sources(){
        new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Проверить распознавание")
            .setItems(new String[]{"Выбрать из галереи","Открыть файл","Демо · FoodSeg103 · 24 фото","Несколько тарелок · 16 фото","Мои снимки","Справка"},(d,i)->{
                if(i==4){showShots();return;}
                if(i==5){help();return;}
                if(i==2){demo();return;}
                if(i==3){trays();return;}
                if(i==0&&Build.VERSION.SDK_INT>=33){
                    try{
                        startActivityForResult(new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("image/*"),6);
                        return;
                    }catch(ActivityNotFoundException ignored){}
                }
                photo();
            }).setNegativeButton("Отмена",null).show();
    }
    void trays(){
        if(loading||training||!ready){toast("Дождитесь окончания обработки");return;}
        stop();loading=true;refresh();
        new TrayDemo(this,(pixels,useTrays)->analyze(pixels,true,useTrays)).start(worker,()->{
            loading=false;refresh();start();
        });
    }
    void demo(){
        if(loading||training||!ready){toast("Дождитесь окончания обработки");return;}
        stop();loading=true;refresh();
        new Demo(this,pixels->analyze(pixels,false)).start(worker,()->{
            loading=false;refresh();start();
        });
    }
    static int[] square(ImageDecoder.Source source)throws IOException{
        int n=Engine.N;
        Bitmap b=ImageDecoder.decodeBitmap(source,(d,info,src)->{
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            float k=(float)n/Math.max(w,h);
            d.setTargetSize(Math.max(1,Math.round(w*k)),Math.max(1,Math.round(h*k)));
        });
        Bitmap square=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(square);c.drawColor(0xff727272);c.drawBitmap(b,(n-b.getWidth())/2f,(n-b.getHeight())/2f,null);
        int[] rgb=new int[n*n];square.getPixels(rgb,0,n,0,0,n,n);
        b.recycle();square.recycle();return rgb;
    }
    void photo(){
        try{
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),6);
        }catch(ActivityNotFoundException e){toast("Нет приложения для выбора фото");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==9&&result==RESULT_OK&&data!=null&&data.getData()!=null){
            Uri out=data.getData();
            worker.execute(()->{
                try{dataset.export(getContentResolver().openOutputStream(out),db);runOnUiThread(()->toast("Архив YOLO готов"));}
                catch(Exception e){runOnUiThread(()->toast("Не удалось записать ZIP"));}
            });return;
        }
        if(request!=6||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();stop();clear();loading=true;refresh();
        worker.execute(()->{
            try{
                int[] rgb=square(ImageDecoder.createSource(getContentResolver(),uri));
                Engine.Scan s=analyze(rgb,true);
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    scan=s;loading=false;frozen=true;scope.freeze(s);scope.scene=s.objects();align();recalculate();
                });
            }catch(Exception e){runOnUiThread(()->{loading=false;refresh();start();fail(e);});}
        });
    }
    interface Accepted{void run(double value);}
    void number(String title,String message,String initial,double min,double max,Accepted action){
        EditText field=new EditText(this);field.setTextColor(INK);field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_NUMBER|(min<1||max<100?InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        field.setText(initial);field.selectAll();
        LinearLayout wrap=group(false);wrap.setPadding(dp(20),dp(10),dp(20),0);wrap.addView(field,-1,-2);
        AlertDialog d=new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert).setTitle(title).setMessage(message).setView(wrap)
            .setNegativeButton("Отмена",null).setPositiveButton("Применить",null).show();
        d.getButton(-1).setOnClickListener(v->{
            try{
                double a=Double.parseDouble(field.getText().toString().trim().replace(',','.'));
                if(a>=min&&a<=max){action.run(a);d.dismiss();return;}
            }catch(Exception ignored){}
            field.setError("От "+num(min)+" до "+num(max));
        });
        field.requestFocus();
    }
    void diameter(){
        if(scope.plates.length>1&&!frozen)freeze();
        number(scope.plates.length>1?"Диаметр тарелки №"+(scope.active+1)+", см":"Диаметр тарелки, см","Измерьте тарелку от края до края через центр. Совместите внешний ободок с кругом.",num(cm),8,60,v->{
            cm=Math.round(v*10)/10.;
            if(scope.plates.length<2)prefs.edit().putInt("plate",(int)Math.round(cm*10)).apply();
            refresh();
        });
    }
    void edit(Meal.Item item){
        String[] options=item.source==0?new String[]{"Изменить вес","Заменить продукт","Удалить"}:
            new String[]{"Изменить вес","Заменить продукт","Удалить",db[item.id].key==null?"Вернуть расчёт по площади":"Стандартная порция"};
        Meal.Food food=db[item.id];double[] m=food.macro;
        LinearLayout details=group(false);details.setPadding(dp(22),dp(20),dp(22),dp(10));
        details.addView(text(food.name+" · "+item.weight(db,cm)+" г",20,INK,true));
        gap(details,9);
        details.addView(text("На 100 г   "+num(m[0])+" ккал\nБ "+num(m[1])+" г   Ж "+num(m[2])+" г   У "+num(m[3])+" г",15,MUTED,false));
        new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert).setCustomTitle(details).setItems(options,(dialog,i)->{
            switch(i){
                case 0:number(food.name+", г","Введите массу съедобной части.",String.valueOf(item.weight(db,cm)),1,10000,v->{item.manual=(int)Math.round(v);refresh();});break;
                case 1:pick(item);break;
                case 2:if(item.source>0)removed.add(item.source);meal.items.remove(item);refresh();break;
                case 3:item.manual=0;recalculate();break;
            }
        }).show();
    }
    void addItem(int id,int grams){
        Meal.Item item=new Meal.Item(0,0,0);
        item.id=id;item.manual=grams;meal.items.add(item);refresh();
    }
    void pick(Meal.Item item){
        int previous=db.length;
        select(id->{
            if(item!=null){item.id=id;if(db[id].key!=null)item.manual=db[id].serving;refresh();}
            else if(id>=previous)addItem(id,db[id].serving);
            else number(db[id].name+", г","Укажите вес порции.",String.valueOf(db[id].key==null?100:db[id].serving),
                1,10000,v->addItem(id,(int)Math.round(v)));
        });
    }
    void select(java.util.function.IntConsumer chosen){
        new ProductPicker(this,chosen).open();
    }
    String summary(){
        double[] a=meal.totals(db,cm);
        String date=new SimpleDateFormat("dd.MM.yyyy  HH:mm",Locale.getDefault()).format(new Date());
        String entry=date+"    ·    "+(Double.isFinite(a[0])?String.valueOf(Math.round(a[0])):"—")+" ккал\n"+Math.round(a[4])+" г     Б "+num(a[1])+"   Ж "+num(a[2])+"   У "+num(a[3]);
        if(scope.plates.length>1)entry+="\nТарелка №"+(scope.active+1)+" · Ø "+num(cm)+" см";
        for(Meal.Item i:meal.items)entry+="\n"+db[i.id].name+"   "+i.weight(db,cm)+" г";
        return entry;
    }
    void save(){
        if(meal.items.isEmpty()){ingredients();return;}
        String entry=summary();
        cloud.confirmation(Cloud.id(),scan,meal,db,cm,scope,entry,null,true).run();
        recordMeal(entry);
    }
    void recordMeal(String entry){
        String all=entry+"\n\n"+prefs.getString("log","");
        String[] parts=all.split("\n\n");if(parts.length>100)all=TextUtils.join("\n\n",Arrays.copyOf(parts,100));
        prefs.edit().putString("log",all).apply();toast(cloud.enabled()&&cloud.photos()?"В дневнике · фото в очереди Firebase":"Сохранено в дневнике");
        if(scope.plates.length>1){
            saved.add(scope.active);
            if(saved.size()<scope.plates.length){nextPlate();return;}
        }
        frozen=false;clear();refresh();start();
    }
    void history(){new CloudView(this,cloud).local(0);}
    void historyText(){
        new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert).setTitle("Сводки · телефон").setNeutralButton(cloud.configured?"Облако":null,(d,i)->new CloudView(this,cloud).open()).setMessage(prefs.getString("log","Здесь появятся сохранённые порции."))
            .setPositiveButton("Закрыть",null).setNegativeButton("Очистить",(d,i)->new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert)
            .setMessage("Удалить сводки и фото дневника на телефоне? Разметка и облачные записи останутся.").setNegativeButton("Отмена",null)
            .setPositiveButton("Очистить",(dlg,j)->cloud.clearDiary()).show()).show();
    }
    void help(){
        new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert).setTitle("FoodLens").setMessage(
            "Если видны несколько тарелок, коснитесь нужного круга или номера. Зелёный круг показывает выбранную порцию. Уточните Ø каждой тарелки. Сохранение добавит только выбранную тарелку и откроет следующую. Возобновление камеры закроет кадр.\n\nКоснитесь списка продуктов для правки. «Последний кадр» означает, что при кратком пропуске показан предыдущий снимок с распознанной едой. При паузе откроется именно он.\n\nКамера ищет еду во всём кадре, в том числе вне тарелок. Чтобы вернуться от выбранной порции ко всем меткам, нажмите «Весь кадр».\n\nКнопка «Видео» записывает интерфейс, камеру с разметкой или чистую камеру. Микрофон можно включить перед записью. Красный квадрат завершает запись.\n\n Режим «Два масштаба» проверяет каждый кадр дважды. Для более частого обновления отключите его в настройках модели.\n\nДля выбора из галереи или проверки на 24 тестовых снимках нажмите «Фото и демо» в режиме камеры.\n\nЗадайте реальный диаметр кнопкой Ø. Снимайте прямо сверху. Зелёный ободок показывает найденную тарелку. Если автоматический поиск не сработал, совместите тарелку с пунктиром.\n\n"+
            "Пауза останавливает кадр. Перетащите круг или его край. Коснитесь блока КБЖУ для правки состава. Кнопка с галочкой сохраняет запись в дневник. Если синхронизация фото включена, кадр отправится в Firebase. Для сохранения снимка с разметкой нажмите вторую кнопку внизу и подтвердите разметку.\n\n"+
            "Для своего продукта укажите вес и, если знаете, КБЖУ на 100 г. В разметке выберите «Обвести» и укажите продукт.\n\n"+
            "Вес встроенных продуктов оценён по видимой площади и типичной толщине слоя. КБЖУ взяты по образцам USDA. Высота, масло и скрытые ингредиенты могут сильно изменить расчёт. Процент у продукта — оценка YOLO, «моё» — результат локальной поправки.")
            .setPositiveButton("Понятно",null).show();
    }
    void annotate(){
        if(scan==null)return;
        Engine.Scan frame=scan;
        String meta=summary();
        List<Polygons.Shape> shapes=Polygons.trace(frame,meal,scope.cx,scope.cy,scope.r);
        File previous=correction();
        if(previous!=null&&previous.isFile()){
            try{shapes.clear();shapes.addAll(Polygons.parse(Dataset.read(previous)));}
            catch(Exception e){toast("Не удалось прочитать правки");return;}
        }
        new Annotation(this,frame,shapes,()->{
            if(shapes.isEmpty()){
                if(previous==null){toast("Сначала сохраните снимок кнопкой камеры");return;}
                try{ShotStore.update(previous,shapes);toast("Отмечено на телефоне · Нет еды");}
                catch(IOException e){toast("Не удалось сохранить правку");}
                return;
            }
            if(meal.items.isEmpty()){storeSample(frame,shapes,meta,false);return;}
            new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("Добавить и в дневник?")
                .setMessage(meta+"\n\nВ дневнике сохранится этот состав с фото и разметкой. Изменения контуров не пересчитывают порцию.")
                .setPositiveButton("В дневник и датасет",(d,i)->storeSample(frame,shapes,meta,true))
                .setNegativeButton("Только датасет",(d,i)->storeSample(frame,shapes,meta,false)).show();
        }).open();
    }
    private void storeSample(Engine.Scan frame,List<Polygons.Shape> shapes,String meta,boolean diary){
        loading=true;refresh();
        String id=Cloud.id();
        File correction=correction();
        Runnable sync=cloud.confirmation(id,frame,meal,db,cm,scope,meta,shapes,diary);
        worker.execute(()->{
            try{
                dataset.save(frame,shapes,meta,id);
                if(correction!=null)ShotStore.update(correction,shapes);
                sync.run();
                runOnUiThread(()->{
                    loading=false;
                    if(diary)recordMeal(meta);
                    else{refresh();toast("Снимок и разметка сохранены");}
                });
            }catch(Exception e){runOnUiThread(()->{loading=false;refresh();toast("Ошибка сохранения. "+e.getMessage());});}
        });
    }
    String food(int id){return db[id].name;}
    private boolean training;
    void train(){
        if(training||!ready)return;
        if(!frozen)stop();
        training=true;toast("Обучаю классификатор на телефоне");
        worker.execute(()->{
            try{
                Personal head=dataset.train();
                engine.head=head;
                runOnUiThread(()->{
                    prefs.edit().putBoolean("personal",true).apply();apply();
                    toast("Обучено по объектам — "+head.samples.size());
                });
            }catch(Exception e){runOnUiThread(()->toast("Обучение не завершено. "+e.getMessage()));}
            finally{runOnUiThread(()->{training=false;refresh();start();});}
        });
    }
    void library(){
        if(!ready||training){toast("Подождите завершения обработки");return;}
        File[] items=dataset.entries();
        String log=prefs.getString("log","");
        String info="Дневник на телефоне · "+(log.isEmpty()?0:log.split("\n\n").length)+" сводок · "+cloud.entries().length+" записей в кэше\nСнимков с разметкой · "+items.length+"\n"+(engine.head==null?"Базовая модель":"Обучено объектов • "+engine.head.samples.size())+
            "\n\nОбучение меняет классификацию уже найденных областей. Маски строит исходная YOLO. Оригиналы хранятся на телефоне."+(cloud.configured?" В облако попадают только подтверждённые записи и фото.\n\nFirebase · "+cloud.status()+"\n"+(cloud.account().isEmpty()?"Войдите в Google до переустановки.":cloud.account()):"");
        LinearLayout l=group(false);l.setPadding(dp(20),dp(12),dp(20),dp(10));
        ScrollView scroll=new ScrollView(this);scroll.addView(l);l.addView(text(info,15,MUTED,false));
        AlertDialog dlg=new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert).setTitle("Мои данные").setView(scroll).setPositiveButton("Готово",null).create();
        if(cloud.configured){
            gap(l,12);l.addView(button(cloud.account().isEmpty()?"Войти через Google":"Аккаунт и восстановление",MINT,INK,()->{dlg.dismiss();new CloudView(this,cloud).account();}),-1,dp(46));
            gap(l,8);l.addView(button("Облако и исправления",MINT,INK,()->{dlg.dismiss();new CloudView(this,cloud).open();}),-1,dp(46));
        }
        gap(l,8);l.addView(button("Мои снимки · "+shots().entries().length,MINT,INK,()->{dlg.dismiss();showShots();}),-1,dp(46));
        gap(l,8);l.addView(button("Демо · FoodSeg103 · 24 фото",MINT,INK,()->{dlg.dismiss();demo();}),-1,dp(46));
        gap(l,8);l.addView(button("Несколько тарелок · 16 фото",MINT,INK,()->{dlg.dismiss();trays();}),-1,dp(46));
        if(items.length>0){
            gap(l,14);l.addView(button("Дообучить на телефоне",0xff007aff,WHITE,()->{dlg.dismiss();train();}),-1,dp(46));
            gap(l,8);l.addView(button("Экспорт YOLO Seg • ZIP",MINT,INK,()->{
                dlg.dismiss();startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE,"FoodLens-YOLO.zip"),9);
            }),-1,dp(46));
            gap(l,8);l.addView(button("Просмотреть снимки",MINT,INK,()->{dlg.dismiss();browse(items);}),-1,dp(46));
        }else{gap(l,16);l.addView(text("Для первого примера нажмите круглую кнопку камеры, выберите «Разметка», обведите продукт и сохраните снимок.",15,INK,false));}
        if(engine.head!=null){gap(l,8);l.addView(button("Сбросить обучение",MINT,INK,()->{
            new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert).setMessage("Удалить обученные веса? Снимки останутся.").setNegativeButton("Отмена",null)
                .setPositiveButton("Сбросить",(x,i)->{dataset.model.delete();engine.head=null;refresh();dlg.dismiss();}).show();
        }),-1,dp(46));}
        if(items.length==1){gap(l,10);l.addView(text("Для отдельной валидации при экспорте добавьте ещё один кадр.",13,MUTED,false));}
        dlg.show();
    }
    void browse(File[] items){
        String[] list=new String[items.length];SimpleDateFormat fmt=new SimpleDateFormat("dd MMM  HH:mm:ss",new Locale("ru"));
        for(int i=0;i<items.length;i++)list[i]=fmt.format(new Date(items[i].lastModified()));
        new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert).setTitle("Разметка").setItems(list,(dlg,id)->{
            File dir=items[id];
            try{
                String meta=new String(java.nio.file.Files.readAllBytes(new File(dir,"meal.txt").toPath()),"UTF-8");
                String txt=new String(java.nio.file.Files.readAllBytes(new File(dir,"labels.txt").toPath()),"UTF-8");
                Bitmap bmp=BitmapFactory.decodeFile(new File(dir,"frame.png").getPath()).copy(Bitmap.Config.ARGB_8888,true);
                Canvas c=new Canvas(bmp);Paint paint=new Paint(1);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);
                for(Polygons.Shape s:Polygons.parse(txt)){
                    paint.setColor(Scope.colors[s.id%6]);Path path=new Path();path.moveTo(4*s.x(0),4*s.y(0));
                    for(int i=1;i<s.size();i++)path.lineTo(4*s.x(i),4*s.y(i));path.close();c.drawPath(path,paint);
                    meta+="\n• "+food(s.id);
                }
                ImageView img=new ImageView(this);img.setImageBitmap(bmp);img.setAdjustViewBounds(true);
                LinearLayout body=group(false);body.addView(img,-1,-2);body.addView(text(meta,15,INK,false));body.setPadding(dp(18),0,dp(18),0);
                ScrollView scroll=new ScrollView(this);scroll.addView(body);
                new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert).setView(scroll).setPositiveButton("Готово",null).setNegativeButton("Удалить",(d,i)->
                    new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert).setMessage("Удалить снимок, разметку и обученные веса? Для оставшихся примеров запустите обучение снова.")
                    .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(a,j)->{
                        try{Dataset.remove(dir);dataset.model.delete();engine.head=null;refresh();}catch(IOException e){toast("Ошибка удаления");}
                    }).show()).show();
            }catch(IOException e){toast("Ошибка открытия");}
        }).show();
    }
}
