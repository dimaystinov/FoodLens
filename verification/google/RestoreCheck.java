package studio.foodlens;

import android.app.Activity;
import android.graphics.*;
import android.os.Bundle;
import android.util.*;
import android.widget.TextView;
import java.io.*;
import org.json.*;

/** Test-only APK. Firebase Auth Emulator accepts a JSON test identity in place of a Google ID token. */
public final class RestoreCheck extends Activity {
    private void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        TextView status=new TextView(this);status.setPadding(35,180,35,30);setContentView(status);
        Scope scope=new Scope(this);
        new Thread(()->{
            try{
                String stage=runTest(scope);
                Log.i("RestoreCheck","PASS "+stage);
                runOnUiThread(()->status.setText("PASS "+stage));
            }catch(Throwable e){
                Log.e("RestoreCheck","FAIL",e);
                runOnUiThread(()->status.setText(Log.getStackTraceString(e)));
            }
        }).start();
    }
    private String runTest(Scope scope)throws Exception{
        String identity="{\"sub\":\"foodlens-test\",\"email\":\"test@example.com\",\"email_verified\":true}";
        Cloud cloud=Cloud.get(this);
        Firestore db=new Firestore(this);
        Dataset dataset=new Dataset(getFilesDir());
        check(dataset.entries().length==0&&cloud.entries().length==0,"Install cleanly");
        // New guest, also on the second installation before picking the Google account.
        db.page("meals","");
        boolean second=getIntent().getBooleanExtra("second",false);
        if(!second){
            for(int i=2;i<=26;i++){
                JSONObject m=new JSONObject().put("time",i).put("summary","sample "+i).put("photo",false);
                db.commit((1000+i)+"-abc",new JSONObject().put("meals",m));
            }
            int id=dataset.add(new Meal.Food("80e3dfe1-6456-4f91-a2d4-8eb049279dbc","Chef's bar",75,
                new double[]{320,10.5,Double.NaN,Double.NaN}));
            Meal meal=new Meal();
            Meal.Item item=new Meal.Item(0,0,0);item.id=id;item.manual=75;meal.items.add(item);
            Engine.Scan frame=new Engine.Scan(new int[512*512]);
            java.util.Arrays.fill(frame.pixels,Color.BLUE);

            cloud.confirmation("1001-abc",frame,meal,dataset.catalog(new Meal.Food[103]),26,scope,"sample 1",
                Polygons.parse("102 0.25 0.25 0.75 0.25 0.75 0.75 0.25 0.75"),true).run();
            for(int i=0;i<150&&(cloud.entries().length==0||!cloud.status().endsWith(" 0"));i++)Thread.sleep(100);
            check(cloud.entries().length==1&&cloud.status().endsWith(" 0"),"Upload "+cloud.status());
        }else{
            dataset.add(new Meal.Food("1b757b58-1962-4c8a-8758-995b746176b6","Other",100,new double[4]));
            db.commit("1028-abcd",new JSONObject().put("meals",new JSONObject().put("time",28).put("summary","New guest").put("photo",false)));
        }
        check(db.google(identity).equals("test@example.com"),"Google");
        int count=second?27:26;
        for(int i=0;i<2;i++){
            // A new client uses the refresh token stored by Android Keystore.
            cloud.restore(new Firestore(this),dataset,v->{});
            check(cloud.entries().length==count,"Pagination or guest merge");
            check(Dataset.read(cloud.entries()[0]).contains(second?"New guest":"sample 26"),"Order");
            check(cloud.jpeg("1001-abc").length()>0,"JPEG");
            check(dataset.entries().length==1,"Unique sample");
            File dir=dataset.entries()[0];
            check(new File(dir,"features").length()>0,"Features");
            int label=second?104:103;
            check(Polygons.parse(Dataset.read(new File(dir,"labels.txt"))).get(0).id==label,"Polygons");
            Dataset reopened=new Dataset(getFilesDir());
            Meal.Food[] base=new Meal.Food[103];
            java.util.Arrays.fill(base,new Meal.Food("0\tbase\t1\t1\t1\t1\t1"));
            Meal.Food[] foods=reopened.catalog(base);
            check(foods.length==label+1&&foods[label].name.equals("Chef's bar")&&foods[label].serving==75,"Catalog");
            JSONObject fields=new JSONObject(Dataset.read(new File(getFilesDir(),"diary/1001-abc.json"))).getJSONObject("fields");
            check(!fields.has("fat")&&Double.parseDouble(Cloud.value(fields,"kcal"))==240&&fields.has("segments"),"Nutrition");
            ByteArrayOutputStream zip=new ByteArrayOutputStream();
            reopened.export(zip,foods);
            java.util.zip.ZipInputStream in=new java.util.zip.ZipInputStream(new ByteArrayInputStream(zip.toByteArray()));
            check(in.getNextEntry().getName().equals("data.yaml"),"Export");
            BufferedReader reader=new BufferedReader(new InputStreamReader(in));
            boolean ok=false;
            for(String row;(row=reader.readLine())!=null;)if(row.trim().equals((label-1)+": 'Chef''s bar'"))ok=true;
            in.close();check(ok,"YAML custom label");
        }
        if(second){
            getSharedPreferences("lens",0).edit().putString("log","Old text entry").apply();
            JSONObject review=new JSONObject().put("time",27).put("photo",false).put("annotation",true)
                .put("summary","sample 1").put("custom",dataset.definitions("103 0 0 1 0 1 1"))
                .put("segments","103 0.25 0.25 0.75 0.25 0.75 0.75 0.25 0.75");
            db.commit("1001-abc",new JSONObject().put("reviews",review));
            cloud.archive(db,dataset);
            cloud.archive(db,dataset);
            check(cloud.entries().length==28,"Archive idempotence");
            JSONObject fields=db.scan("reviews","").getJSONArray("documents").getJSONObject(0).getJSONObject("fields");
            check("true".equals(Cloud.value(fields,"photo"))&&Cloud.value(fields,"segments").startsWith("103 "),"Photo attachment");
        }
        db.signOut();
        check(!cloud.enabled(),"Logged out");
        try{db.page("meals","");throw new AssertionError("Session not cleared");}catch(Firestore.AccountError ok){}
        db.google(identity);
        check(!cloud.account().isEmpty(),"Sign back in");
        return second?"reinstall, merge, offline files, legacy archive":"guest link, refresh, pagination, repeat, sign-out";
    }
}
