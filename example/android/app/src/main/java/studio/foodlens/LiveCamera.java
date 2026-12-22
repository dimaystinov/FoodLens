package studio.foodlens;

import android.hardware.Camera;
import android.graphics.*;
import android.view.TextureView;
import java.util.*;

@SuppressWarnings("deprecation")
final class LiveCamera {
    interface Listener {void frame(byte[] bytes,int width,int height,int rotation);}
    private Camera camera;
    void open(TextureView texture,Listener listener) throws Exception {
        if(camera!=null)return;
        Camera.CameraInfo info=new Camera.CameraInfo();
        int id=0;
        for(;id<Camera.getNumberOfCameras();id++){
            Camera.getCameraInfo(id,info);
            if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK)break;
        }
        Camera c=camera=Camera.open(id);
        Camera.Parameters p=c.getParameters();
        Camera.Size s=Collections.min(p.getSupportedPreviewSizes(),Comparator.comparingInt(a->Math.abs(a.width-1280)+Math.abs(a.height-720)));
        p.setPreviewSize(s.width,s.height); p.setPreviewFormat(ImageFormat.NV21);
        if(p.getSupportedFocusModes().contains("continuous-picture"))p.setFocusMode("continuous-picture");
        c.setParameters(p);
        int angle=info.orientation;
        c.setDisplayOrientation(angle);
        int w=s.width,h=s.height;
        Matrix matrix=new Matrix();
        float ratio=angle%180==0?(float)w/h:(float)h/w;
        ratio/=((float)texture.getWidth()/texture.getHeight());
        matrix.setScale(Math.max(1f,ratio),Math.max(1f,1f/ratio),texture.getWidth()/2f,texture.getHeight()/2f);
        texture.setTransform(matrix);
        c.setPreviewTexture(texture.getSurfaceTexture());
        c.setPreviewCallbackWithBuffer((b,cam)->{
            if(cam!=camera||b==null)return;
            listener.frame(b,w,h,angle);
            cam.addCallbackBuffer(b);
        });
        for(int i=0;i<3;i++)c.addCallbackBuffer(new byte[w*h*3/2]);
        c.startPreview();
    }
    void zoom(int percent){
        if(camera==null)return;
        Camera.Parameters p=camera.getParameters();
        if(!p.isZoomSupported())return;
        List<Integer> zooms=p.getZoomRatios();int best=0;
        for(int i=1;i<zooms.size();i++)if(Math.abs(zooms.get(i)-percent)<Math.abs(zooms.get(best)-percent))best=i;
        p.setZoom(best);camera.setParameters(p);
    }
    void light(boolean enabled){
        if(camera==null)return;
        Camera.Parameters p=camera.getParameters();
        if(p.getSupportedFlashModes()!=null&&p.getSupportedFlashModes().contains("torch")){
            p.setFlashMode(enabled?"torch":"off");camera.setParameters(p);
        }
    }
    void close(){
        if(camera==null)return;
        Camera c=camera;camera=null;
        try{c.setPreviewCallbackWithBuffer(null); c.stopPreview();}finally{c.release();}
    }
}
