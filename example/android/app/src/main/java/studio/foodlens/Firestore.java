package studio.foodlens;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.security.keystore.*;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Single network thread. Only the public Firebase client configuration ships in the APK. */
final class Firestore {
    static final String HOST="https://firestore.googleapis.com/v1/";
    private static final String ALIAS="foodlens.auth.v1";
    private static final String AUTH="https://identitytoolkit.googleapis.com/v1/accounts:";
    private final String key,base;
    static final class AccountError extends IOException {
        AccountError(String message){super(message);}
    }
    private static final class Linked extends IOException {}
    static String googleClient(Context ctx)throws Exception{
        try(InputStream f=ctx.getAssets().open("firebase.json")){
            return new JSONObject(read(f)).getString("webClientId");
        }
    }
    private final SharedPreferences session;
    private String uid,token;
    private long expires;
    Firestore(Context context)throws Exception{
        session=context.getSharedPreferences("firebase",0);
        try(InputStream f=context.getAssets().open("firebase.json")){
            JSONObject cfg=new JSONObject(read(f));
            key=cfg.getString("apiKey");
            base="projects/"+cfg.getString("projectId")+"/databases/(default)/documents";
        }
    }
    private static String read(InputStream stream)throws IOException{
        try(BufferedReader r=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))){
            StringBuilder result=new StringBuilder();String line;
            while((line=r.readLine())!=null)result.append(line);
            return result.toString();
        }
    }
    private JSONObject http(String url,String data,boolean form,String bearer)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(12000);c.setReadTimeout(18000);
        c.setUseCaches(false);c.setInstanceFollowRedirects(false);
        try{
            if(bearer!=null)c.setRequestProperty("Authorization","Bearer "+bearer);
            if(data!=null){
                c.setRequestMethod("POST");c.setDoOutput(true);
                c.setRequestProperty("Content-Type",form?"application/x-www-form-urlencoded":"application/json");
                try(OutputStream out=c.getOutputStream()){out.write(data.getBytes(StandardCharsets.UTF_8));}
            }
            int code=c.getResponseCode();
            if(code==401)expires=0;
            if(code==400&&url.startsWith(AUTH+"signInWithIdp")){
                JSONObject err=new JSONObject(read(c.getErrorStream())).getJSONObject("error");
                String reason=err.optString("message").split(" : ")[0];
                if(reason.equals("FEDERATED_USER_ID_ALREADY_LINKED")||reason.equals("EMAIL_EXISTS")
                    ||reason.equals("PROVIDER_ALREADY_LINKED"))throw new Linked();
                throw new AccountError("Google не подтвердил вход. Повторите выбор аккаунта.");
            }
            if(code!=200)throw new IOException("Firebase HTTP "+code);
            return new JSONObject(read(c.getInputStream()));
        }finally{c.disconnect();}
    }
    private SecretKey deviceKey(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        if(!create)throw new IOException("Missing device key");
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    private void login()throws Exception{
        if(SystemClock.elapsedRealtime()<expires)return;
        String old=session.getString("refresh",null);
        if(old==null&&session.contains("owner"))throw new AccountError("Войдите в Google для доступа к облаку.");
        SecretKey local=deviceKey(old==null);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        String refresh;
        if(old==null){
            JSONObject account=http(AUTH+"signUp?key="+key,
                "{\"returnSecureToken\":true}",false,null);
            uid=account.getString("localId");token=account.getString("idToken");
            refresh=account.getString("refreshToken");
        }else{
            byte[] iv=Base64.decode(session.getString("iv",""),Base64.DEFAULT);
            cipher.init(Cipher.DECRYPT_MODE,local,new GCMParameterSpec(128,iv));
            String secret=new String(cipher.doFinal(Base64.decode(old,Base64.DEFAULT)),StandardCharsets.UTF_8);
            JSONObject account=http("https://securetoken.googleapis.com/v1/token?key="+key,
                "grant_type=refresh_token&refresh_token="+URLEncoder.encode(secret,"UTF-8"),true,null);
            uid=account.getString("user_id");token=account.getString("id_token");
            refresh=account.getString("refresh_token");
        }
        persist(uid,token,refresh,null);
    }
    private void persist(String nextUid,String nextToken,String refresh,String email)throws Exception{
        if(!nextUid.equals(session.getString("owner",nextUid)))
            throw new AccountError("На устройстве сохранён другой дневник. Выберите прежний аккаунт Google.");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,deviceKey(true));
        String encoded=Base64.encodeToString(cipher.doFinal(refresh.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        SharedPreferences.Editor edit=session.edit().putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
            .putString("refresh",encoded);
        if(email!=null)edit.putString("owner",nextUid).putString("email",email);
        if(!edit.commit())throw new IOException("Session write");
        uid=nextUid;token=nextToken;expires=SystemClock.elapsedRealtime()+3300000;
    }
    void signOut()throws Exception{
        // Keep the owner pin: never expose queued changes to another Google account.
        if(!session.contains("owner"))throw new AccountError("Сначала привяжите Google.");
        token=null;expires=0;uid=null;
        if(!session.edit().remove("refresh").remove("iv").remove("email").commit())throw new IOException("Session write");
    }
    String google(String credential)throws Exception{
        boolean guest=!session.contains("owner")&&session.contains("refresh");
        JSONObject req=new JSONObject().put("requestUri","http://localhost").put("returnSecureToken",true)
            .put("postBody","id_token="+URLEncoder.encode(credential,"UTF-8")+"&providerId=google.com");
        if(guest){login();req.put("idToken",token);}
        if(session.contains("owner"))req.put("autoCreate",false);
        String url=AUTH+"signInWithIdp?key="+key;
        JSONObject account;
        try{
            account=http(url,req.toString(),false,null);
        }catch(Linked e){
            if(!guest)throw new AccountError("Выберите аккаунт, связанный с дневником.");
            // A reinstall may already have a new guest UID. Sign into the existing Google UID.
            req.remove("idToken");req.put("autoCreate",false);
            account=http(url,req.toString(),false,null);
        }
        if(account.optBoolean("needConfirmation")||!account.has("idToken")||!account.has("refreshToken"))
            throw new AccountError("Не удалось подтвердить аккаунт Google. Гостевой дневник сохранён.");
        String target=account.getString("localId"),access=account.getString("idToken");
        if(guest&&!target.equals(uid))copyGuest(target,access);
        String email=account.optString("email","Google");
        persist(target,access,account.getString("refreshToken"),email);
        return email;
    }
    // Both sessions are authenticated independently. Keep the guest session until all copies succeed.
    private void copyGuest(String target,String access)throws Exception{
        for(String kind:new String[]{"photos","meals","reviews"}){
            String cursor="";
            do{
                JSONObject page=scan(kind,cursor);
                JSONArray docs=page.optJSONArray("documents");
                for(int i=0;docs!=null&&i<docs.length();i++){
                    JSONObject doc=docs.getJSONObject(i);
                    String name=doc.getString("name");
                    String dest=base+"/users/"+target+"/"+kind+name.substring(name.lastIndexOf('/'));
                    JSONObject update=new JSONObject().put("name",dest).put("fields",doc.getJSONObject("fields"));
                    JSONArray writes=new JSONArray().put(new JSONObject().put("update",update));
                    http(HOST+base+":commit",new JSONObject().put("writes",writes).toString(),false,access);
                }
                cursor=page.optString("nextPageToken");
            }while(!cursor.isEmpty());
        }
    }
    private String path(String suffix){return base+"/users/"+uid+"/"+suffix;}
    static JSONObject fields(JSONObject values)throws JSONException{
        JSONObject fields=new JSONObject();
        for(Iterator<String> it=values.keys();it.hasNext();){
            String name=it.next();Object v=values.get(name);
            String type=v instanceof Boolean?"boolean":v instanceof Double||v instanceof Float?"double":
                v instanceof Number?"integer":name.equals("jpeg")?"bytes":"string";
            if(v instanceof JSONArray||v instanceof JSONObject)v=v.toString();
            fields.put(name,new JSONObject().put(type+"Value",type.equals("integer")?v.toString():v));
        }
        return fields;
    }
    void attachPhoto(String id,JSONObject photo)throws Exception{
        login();
        JSONObject update=new JSONObject().put("name",path("reviews/"+id))
            .put("fields",fields(new JSONObject().put("photo",true)));
        JSONArray writes=new JSONArray().put(new JSONObject().put("update",update)
            .put("updateMask",new JSONObject().put("fieldPaths",new JSONArray().put("photo")))
            .put("currentDocument",new JSONObject().put("exists",true)));
        writes.put(new JSONObject().put("update",new JSONObject().put("name",path("photos/"+id)).put("fields",fields(photo))));
        http(HOST+base+":commit",new JSONObject().put("writes",writes).toString(),false,token);
    }
    void commit(String id,JSONObject docs)throws Exception{
        login();
        JSONArray writes=new JSONArray();
        for(Iterator<String> it=docs.keys();it.hasNext();){
            String kind=it.next(),name=path(kind+"/"+id);
            writes.put(docs.isNull(kind)?new JSONObject().put("delete",name):
                new JSONObject().put("update",new JSONObject().put("name",name).put("fields",fields(docs.getJSONObject(kind)))));
        }
        http(HOST+base+":commit",new JSONObject().put("writes",writes).toString(),false,token);
    }
    JSONObject page(String kind,String cursor)throws Exception{
        return list(kind,cursor,"orderBy=time%20desc&");
    }
    JSONObject scan(String kind,String cursor)throws Exception{
        return list(kind,cursor,"");
    }
    private JSONObject list(String kind,String cursor,String order)throws Exception{
        login();
        return http(HOST+path(kind)+"?"+order+"pageSize=25"+
            (cursor.isEmpty()?"":"&pageToken="+URLEncoder.encode(cursor,"UTF-8")),null,false,token);
    }
    byte[] photo(String id)throws Exception{
        login();
        JSONObject doc=http(HOST+path("photos/"+id),null,false,token);
        return Base64.decode(doc.getJSONObject("fields").getJSONObject("jpeg").getString("bytesValue"),Base64.DEFAULT);
    }
}
