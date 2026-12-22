package studio.foodlens;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.view.inspector.WindowInspector;
import java.io.IOException;
import java.util.Locale;

/** One foreground clip. Only app-owned surfaces are read. No display projection. */
final class ClipRecorder {
    static final int INTERFACE=0, ANNOTATED=1, CLEAN=2;
    private static final int FPS=20;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Activity host;
    private final TextureView preview;
    private final Scope scope;
    private final Runnable finish;
    private final ContentResolver resolver;
    final int mode;
    final boolean mic;
    private Uri uri;
    private ParcelFileDescriptor file;
    private MediaRecorder recorder;
    private Surface encoder;
    private SurfaceView flutter;
    private Bitmap frame;
    private boolean running;
    private long started, lastFrame;
    private int frames;
    private final Runnable tick=this::capture;

    ClipRecorder(Activity host,TextureView preview,Scope scope,int mode,boolean mic,Runnable finish){
        this.host=host;this.preview=preview;this.scope=scope;this.mode=mode;this.mic=mic;
        this.finish=finish;resolver=host.getContentResolver();
    }
    private SurfaceView surface(View v){
        if(v instanceof io.flutter.embedding.android.FlutterSurfaceView)return (SurfaceView)v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){
                SurfaceView found=surface(group.getChildAt(i));
                if(found!=null)return found;
            }
        }
        return null;
    }
    String timer(){
        long seconds=(SystemClock.elapsedRealtime()-started)/1000;
        return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
    }
    void start() throws IOException{
        if(mode==INTERFACE){
            flutter=surface(host.getWindow().getDecorView());
            if(flutter==null)throw new IOException("Flutter surface unavailable");
        }
        View source=flutter==null?preview:flutter;
        if(source.getWidth()==0||source.getHeight()==0)throw new IOException("Empty preview");
        int width=720,height=Math.min(1920,16*Math.round(45f*source.getHeight()/source.getWidth()));
        frame=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        ContentValues meta=new ContentValues();
        meta.put(MediaStore.Video.Media.DISPLAY_NAME,"FoodLens_"+System.currentTimeMillis()+".mp4");
        meta.put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");
        if(Build.VERSION.SDK_INT>=29){
            meta.put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/FoodLens");
            meta.put(MediaStore.Video.Media.IS_PENDING,1);
        }
        uri=resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,meta);
        if(uri==null)throw new IOException("MediaStore insert");
        file=resolver.openFileDescriptor(uri,"rw");
        if(file==null)throw new IOException("MediaStore file");
        recorder=Build.VERSION.SDK_INT>=31?new MediaRecorder(host):new MediaRecorder();
        if(mic)recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        recorder.setVideoSize(width,height);
        recorder.setVideoFrameRate(FPS);
        recorder.setVideoEncodingBitRate(5000000);
        if(mic){
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(96000);
        }
        recorder.setOutputFile(file.getFileDescriptor());
        recorder.setOnErrorListener((r,w,e)->{if(running)finish.run();});
        recorder.setOnInfoListener((r,w,e)->{
            if(running&&w==MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED)finish.run();
        });
        recorder.prepare();encoder=recorder.getSurface();recorder.start();
        started=lastFrame=SystemClock.elapsedRealtime();running=true;main.post(tick);
    }
    private void capture(){
        if(!running)return;
        long next=SystemClock.uptimeMillis()+1000/FPS;
        try{
            if(flutter!=null){
                PixelCopy.request(flutter,frame,status->render(status==PixelCopy.SUCCESS,next),main);
            }else{
                render(preview.isAvailable()&&preview.getBitmap(frame)!=null,next);
            }
        }catch(RuntimeException e){failure(e);}
    }
    private void failure(RuntimeException e){
        android.util.Log.e("FoodLens","Video frame",e);
        if(running)finish.run();
    }
    private void render(boolean available,long next){
        if(!running)return;
        try{
            if(available){
                Canvas out=encoder.lockHardwareCanvas();
                try{
                    out.drawBitmap(frame,0,0,null);
                    if(mode==ANNOTATED){
                        out.scale((float)frame.getWidth()/scope.getWidth(),(float)frame.getHeight()/scope.getHeight());
                        scope.drawOverlay(out,true);
                    }else if(mode==INTERFACE&&Build.VERSION.SDK_INT>=29)dialogs(out);
                }finally{encoder.unlockCanvasAndPost(out);}
                frames++;lastFrame=SystemClock.elapsedRealtime();
            }else if(SystemClock.elapsedRealtime()-lastFrame>2000){
                finish.run();return;
            }
            main.postAtTime(tick,next);
        }catch(RuntimeException e){failure(e);}
    }
    // Flutter sheets are already in PixelCopy. Native app dialogs have their own windows.
    private void dialogs(Canvas out){
        View root=host.getWindow().getDecorView();
        out.scale((float)frame.getWidth()/flutter.getWidth(),(float)frame.getHeight()/flutter.getHeight());
        for(View v:WindowInspector.getGlobalWindowViews()){
            if(v==root||!v.isShown()||!(v.getLayoutParams() instanceof WindowManager.LayoutParams))continue;
            WindowManager.LayoutParams lp=(WindowManager.LayoutParams)v.getLayoutParams();
            if(lp.type!=WindowManager.LayoutParams.TYPE_APPLICATION||
               (lp.flags&WindowManager.LayoutParams.FLAG_SECURE)!=0)continue;
            Context context=v.getContext();
            while(context!=host&&context instanceof ContextWrapper)context=((ContextWrapper)context).getBaseContext();
            if(context!=host)continue;
            if((lp.flags&WindowManager.LayoutParams.FLAG_DIM_BEHIND)!=0)out.drawARGB(Math.round(lp.dimAmount*255),0,0,0);
            int[] xy=new int[2],origin=new int[2];v.getLocationOnScreen(xy);flutter.getLocationOnScreen(origin);
            out.save();out.translate(xy[0]-origin[0],xy[1]-origin[1]);v.draw(out);out.restore();
        }
    }
    boolean stop(){
        main.removeCallbacks(tick);
        boolean saved=false;
        if(recorder!=null){
            try{
                if(running){running=false;recorder.stop();saved=frames>0;}
            }catch(RuntimeException e){android.util.Log.w("FoodLens","Incomplete video",e);}
            finally{recorder.release();recorder=null;}
        }
        if(encoder!=null)encoder.release();
        try{
            if(file!=null)file.close();
            if(saved&&Build.VERSION.SDK_INT>=29){
                ContentValues meta=new ContentValues();meta.put(MediaStore.Video.Media.IS_PENDING,0);
                saved=resolver.update(uri,meta,null,null)>0;
            }
        }catch(Exception e){saved=false;}
        if(!saved&&uri!=null)try{resolver.delete(uri,null,null);}catch(RuntimeException ignored){}
        return saved;
    }
}
