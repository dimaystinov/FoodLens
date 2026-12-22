package studio.foodlens;

import android.app.*;
import android.graphics.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import java.io.File;
import androidx.credentials.*;
import androidx.credentials.exceptions.*;
import com.google.android.libraries.identity.googleid.*;
import static studio.foodlens.Cloud.value;

final class CloudView {
    private final MainActivity a;
    private final Cloud cloud;
    private final int theme=android.R.style.Theme_Material_Light_Dialog_Alert;
    CloudView(MainActivity activity,Cloud c){a=activity;cloud=c;}
    private String title(String kind){
        return kind.equals("meals")?"Дневник":kind.equals("reviews")?"Правки и разметка":"Скорость";
    }
    void open(){
        String email=cloud.account();
        new AlertDialog.Builder(a,theme).setTitle("Облако · Финляндия")
            .setItems(new String[]{email.isEmpty()?"Войти через Google":email,"Дневник","Правки и разметка","Скорость","Обновить · "+cloud.status()},(dialog,i)->{
                if(i==0)account();
                else if(i==4){cloud.flush();open();}
                else list(new String[]{"meals","reviews","telemetry"}[i-1],"");
            }).setNegativeButton("Закрыть",null).show();
    }
    void account(){
        String email=cloud.account();
        if(email.isEmpty()){
            new AlertDialog.Builder(a,theme).setTitle("Дневник с Google")
                .setMessage(cloud.disconnected()?"Для доступа к облаку выберите прежний аккаунт этого дневника.":
                    "Войдите до удаления FoodLens. Привяжем облачные записи гостя к выбранному аккаунту и загрузим его дневник, фото и разметку на телефон. Если у аккаунта уже есть дневник, записи объединятся.\n\nПосле переустановки выберите тот же аккаунт.")
                .setPositiveButton("Войти через Google",(d,i)->choose())
                .setNegativeButton("Позже",null).show();
            return;
        }
        new AlertDialog.Builder(a,theme).setTitle("Аккаунт Google").setMessage(email+"\n"+cloud.status()+
            "\n\nПеред удалением приложения дождитесь отправки всех записей. Восстановление добавит недостающие записи на телефон.")
            .setPositiveButton("Восстановить",(d,i)->restore(null))
            .setNeutralButton("Выйти",(d,i)->signOut()).setNegativeButton("Архив",(d,i)->archive()).show();
    }
    private void archive(){
        new AlertDialog.Builder(a,theme).setTitle("Сохранить архив?")
            .setMessage("Отправить в Firebase недостающие сводки и все локальные фото с разметкой для "+cloud.account()+"? Это может вернуть ранее удалённую из облака разметку. У старых текстовых сводок нет исходного фото.")
            .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,i)->{
                AlertDialog wait=new AlertDialog.Builder(a,theme).setMessage("Сохраняю архив…").setCancelable(false).show();
                cloud.request(db->cloud.archive(db,a.dataset),msg->{
                    if(a.isDestroyed())return;
                    wait.dismiss();new AlertDialog.Builder(a,theme).setTitle("Архив сохранён")
                        .setMessage(msg).setPositiveButton("Готово",null).show();
                },msg->{if(!a.isDestroyed()){wait.dismiss();a.toast(msg);}});
            }).show();
    }
    private void choose(){
        try{
            GetSignInWithGoogleOption google=new GetSignInWithGoogleOption.Builder(Firestore.googleClient(a)).build();
            GetCredentialRequest req=new GetCredentialRequest.Builder().addCredentialOption(google).build();
            CredentialManager.create(a).getCredentialAsync(a,req,null,a.getMainExecutor(),
                new CredentialManagerCallback<GetCredentialResponse,GetCredentialException>(){
                    @Override public void onResult(GetCredentialResponse result){
                        if(a.isDestroyed())return;
                        try{
                            Credential c=result.getCredential();
                            if(!GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(c.getType())&&
                                !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_SIWG_CREDENTIAL.equals(c.getType()))
                                throw new IllegalArgumentException();
                            restore(GoogleIdTokenCredential.createFrom(c.getData()).getIdToken());
                        }catch(Exception e){a.toast("Не удалось прочитать ответ Google");}
                    }
                    @Override public void onError(GetCredentialException e){
                        if(a.isDestroyed())return;
                        if(e instanceof GetCredentialCancellationException){a.toast("Вход отменён");return;}
                        a.toast(e instanceof NoCredentialException?"Добавьте аккаунт Google в настройках Android":
                            "Не удалось открыть вход Google. Проверьте сеть и сервисы Google Play.");
                    }
                });
        }catch(Exception e){a.toast("Вход Google недоступен");}
    }
    private void restore(String credential){
        AlertDialog loading=new AlertDialog.Builder(a,theme).setTitle("Восстановление")
            .setMessage(credential==null?"Загружаю записи…":"Проверяю аккаунт Google…").setCancelable(false).show();
        cloud.request(db->{
            if(credential!=null)db.google(credential);
            return cloud.restore(db,a.dataset,msg->{if(loading.isShowing())loading.setMessage(msg);});
        },stats->{
            cloud.flush();
            if(a.isDestroyed())return;
            loading.dismiss();a.refresh();
            new AlertDialog.Builder(a,theme).setTitle("Дневник восстановлен").setMessage(cloud.account()+"\n\n"+stats+
                (cloud.enabled()?"":"\nСинхронизация выключена. Включите её для новых записей."))
                .setPositiveButton("Открыть",(d,i)->a.history()).setNegativeButton("Готово",null).show();
        },msg->{
            if(a.isDestroyed())return;
            loading.dismiss();a.refresh();
            new AlertDialog.Builder(a,theme).setTitle(cloud.account().isEmpty()?"Вход не завершён":"Загрузка прервана")
                .setMessage(msg).setPositiveButton("Повторить",(d,i)->account()).setNegativeButton("Позже",null).show();
        });
    }
    private void signOut(){
        new AlertDialog.Builder(a,theme).setTitle("Выйти из Google?")
            .setMessage("Синхронизация остановится. Записи и снимки останутся на этом телефоне. Для повторного входа понадобится тот же аккаунт.")
            .setNegativeButton("Отмена",null).setPositiveButton("Выйти",(d,i)->cloud.request(db->{
                db.signOut();return true;
            },ok->{
                if(a.isDestroyed())return;
                a.refresh();
                CredentialManager.create(a).clearCredentialStateAsync(new ClearCredentialStateRequest(),null,a.getMainExecutor(),
                    new CredentialManagerCallback<Void,ClearCredentialException>(){
                        public void onResult(Void v){a.toast("Вы вышли из Google");}
                        public void onError(ClearCredentialException e){a.toast("Сеанс Firebase завершён");}
                    });
            },a::toast)).show();
    }
    void local(int start){
        File[] entries=cloud.entries();
        if(entries.length==0){a.historyText();return;}
        try{
            int n=Math.min(25,entries.length-start);
            String[] titles=new String[n];
            JSONObject[] docs=new JSONObject[n];
            for(int i=0;i<n;i++){
                docs[i]=new JSONObject(Dataset.read(entries[start+i]));
                JSONObject fields=docs[i].getJSONObject("fields");
                titles[i]=description(fields,false)+("true".equals(value(fields,"photo"))?"  ·  Фото":"");
            }
            AlertDialog.Builder window=new AlertDialog.Builder(a,theme).setTitle("Дневник · телефон")
                .setItems(titles,(d,i)->detail("local",Integer.toString(start),docs[i]))
                .setNeutralButton(cloud.configured?"Облако":null,(d,i)->open()).setNegativeButton("Сводки",(d,i)->a.historyText());
            if(start+n<entries.length)window.setPositiveButton("Ещё",(d,i)->local(start+n));
            window.show();
        }catch(Exception e){a.historyText();}
    }
    private static String labels(JSONObject fields,String key)throws JSONException{
        JSONArray rows=new JSONArray(value(fields,key));
        List<String> names=new ArrayList<>();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            names.add(row.getString("name")+" "+Math.round(row.getDouble("confidence")*100)+"%");
        }
        return names.isEmpty()?"нет":String.join(", ",names);
    }
    private static String speed(JSONObject f)throws JSONException{
        return String.format(Locale.getDefault(),"%s · %.1f мс / %.1f мс всего",
            value(f,"mode"),Double.parseDouble(value(f,"inference")),Double.parseDouble(value(f,"ms")));
    }
    private String description(JSONObject f,boolean detail)throws JSONException{
        String note=value(f,"summary"),diff=value(f,"changes");
        if(note.isEmpty())return android.text.format.DateFormat.format("dd.MM  HH:mm",Long.parseLong(value(f,"time")))+
            " · "+value(f,"frames")+" кадров\n"+speed(f);
        if(!detail)return note.split("\n")[0]+(diff.isEmpty()?"":"\n"+diff);
        if(!f.has("yolo"))return note+"\n\nИз локального архива";
        return note+"\n\nYOLO · "+labels(f,"yolo")+
            ("true".equals(value(f,"personalized"))?"\nНа экране · "+labels(f,"shown"):"")+
            (diff.isEmpty()?"":"\n\n"+diff)+"\n\n"+speed(f);
    }
    private void list(String kind,String cursor){
        AlertDialog loading=new AlertDialog.Builder(a,theme).setMessage("Читаю из Firebase…").show();
        cloud.request(db->db.page(kind,cursor),page->{
            if(!loading.isShowing()||a.isDestroyed())return;
            loading.dismiss();
            try{
                JSONArray records=page.optJSONArray("documents");
                AlertDialog.Builder dialog=new AlertDialog.Builder(a,theme).setTitle(title(kind)+" · Облако")
                    .setNegativeButton("Назад",(d,i)->open());
                if(records==null||records.length()==0){dialog.setMessage("Записей пока нет. "+cloud.status()).show();return;}
                String[] choices=new String[records.length()];
                for(int i=0;i<choices.length;i++)choices[i]=description(records.getJSONObject(i).getJSONObject("fields"),false);
                dialog.setItems(choices,(d,i)->detail(kind,cursor,records.optJSONObject(i)));
                if(page.has("nextPageToken"))dialog.setPositiveButton("Ещё",(d,i)->list(kind,page.optString("nextPageToken")));
                dialog.show();
            }catch(Exception e){a.toast("Не удалось прочитать запись");}
        },msg->{if(!a.isDestroyed()){loading.dismiss();a.toast(msg);}});
    }
    private void overlay(ImageView image,Bitmap clean,String encoded){
        if(encoded.isEmpty()||clean==null)return;
        byte[] mask=android.util.Base64.decode(encoded,android.util.Base64.DEFAULT);
        if(mask.length!=128*128)return;
        int[] colors={0,0x990085ff,0xa0ff3044,0xb0ffb000};
        int[] pixels=new int[mask.length];
        for(int i=0;i<mask.length;i++)pixels[i]=colors[mask[i]&3];
        Bitmap paint=Bitmap.createBitmap(pixels,128,128,Bitmap.Config.ARGB_8888);
        Bitmap marked=clean.copy(Bitmap.Config.ARGB_8888,true);
        new Canvas(marked).drawBitmap(paint,null,new Rect(0,0,marked.getWidth(),marked.getHeight()),null);
        image.setImageBitmap(marked);
        image.setOnClickListener(v->{
            boolean original=Boolean.TRUE.equals(v.getTag());
            image.setImageBitmap(original?marked:clean);v.setTag(!original);
        });
    }
    private void detail(String kind,String cursor,JSONObject doc){
        try{
            String name=doc.getString("name"),id=name.substring(name.lastIndexOf('/')+1);
            JSONObject fields=doc.getJSONObject("fields");
            LinearLayout body=a.group(false);body.setPadding(a.dp(22),a.dp(12),a.dp(22),a.dp(12));
            ScrollView scroll=new ScrollView(a);scroll.addView(body);
            ImageView image=new ImageView(a);image.setAdjustViewBounds(true);
            body.addView(image,-1,-2);a.gap(body,10);
            if(fields.has("maskIoU")){
                boolean photo="true".equals(value(fields,"photo"));
                String legend="Сходство с разметкой (IoU) · "+Math.round(100*Double.parseDouble(value(fields,"maskIoU")))+"%";
                if(photo)legend+="\nСиний — пропуск, красный — лишнее, жёлтый — другой класс. Нажмите на фото, чтобы скрыть подсветку.";
                body.addView(a.text(legend,14,MainActivity.MUTED,false));a.gap(body,10);
            }
            body.addView(a.text(description(fields,true),16,MainActivity.INK,false));
            if(kind.equals("local")){
                Bitmap clean=BitmapFactory.decodeFile(cloud.jpeg(id).getPath());
                image.setImageBitmap(clean);
                if(clean!=null)overlay(image,clean,value(fields,"difference"));
                new AlertDialog.Builder(a,theme).setTitle("Дневник · телефон").setView(scroll)
                    .setNegativeButton("Назад",(d,i)->local(Integer.parseInt(cursor))).show();
                return;
            }
            AlertDialog dialog=new AlertDialog.Builder(a,theme).setTitle(title(kind)).setView(scroll)
                .setNegativeButton("Назад",(d,i)->list(kind,cursor)).setNeutralButton("Удалить",(d,i)->
                    new AlertDialog.Builder(a,theme).setMessage("Удалить эту запись, фото и связанные правки из облака? Копия на телефоне останется.")
                        .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(b,j)->
                            cloud.delete(id,()->{if(!a.isDestroyed())list(kind,"");},a::toast)).show()).show();
            if("true".equals(value(fields,"photo")))cloud.request(db->db.photo(id),bytes->{
                if(!dialog.isShowing())return;
                Bitmap clean=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                image.setImageBitmap(clean);
                overlay(image,clean,value(fields,"difference"));
            },a::toast);
        }catch(Exception e){a.toast("Не удалось прочитать запись");}
    }
}
