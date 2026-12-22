package studio.foodlens;

final class CameraInput {
    private static int clamp(int x){return x<0?0:Math.min(x,255);}
    static int[] rgb(byte[] frame,int w,int h,int rotation,float aspect){
        return convert(frame,w,h,rotation,aspect,false);
    }
    static int[] full(byte[] frame,int w,int h,int rotation,float aspect){
        return convert(frame,w,h,rotation,aspect,true);
    }
    private static int[] convert(byte[] frame,int w,int h,int rotation,float aspect,boolean full){
        int n=Engine.N;
        int[] pixels=new int[n*n];
        boolean rotated=rotation%180!=0;
        int rw=rotated?h:w,rh=rotated?w:h;
        // Preserve the portrait preview geometry inside the square model input.
        float scale=Math.min(rw,rh*aspect);
        if(full)scale/=aspect;
        for(int j=0;j<n;j++){
            for(int i=0;i<n;i++){
                if(full&&Math.abs((i+.5f)/n-.5f)>aspect*.5f){
                    pixels[j*n+i]=0xff727272;
                    continue;
                }
                int u=Math.min(rw-1,Math.max(0,(int)(rw*.5f+((i+.5f)/n-.5f)*scale)));
                int v=Math.min(rh-1,Math.max(0,(int)(rh*.5f+((j+.5f)/n-.5f)*scale)));
                int x=u,y=v;
                switch(rotation){
                    case 90:x=v;y=h-1-u;break;
                    case 270:x=w-1-v;y=u;break;
                    case 180:x=w-1-u;y=h-1-v;break;
                }
                int lum=Math.max(0,(frame[y*w+x]&255)-16)*298;
                int k=w*h+(y/2)*w+(x&~1);
                int cr=(frame[k]&255)-128,cb=(frame[k+1]&255)-128;
                pixels[j*n+i]=0xff000000|(clamp((lum+409*cr+128)>>8)<<16)|
                    (clamp((lum-100*cb-208*cr+128)>>8)<<8)|clamp((lum+516*cb+128)>>8);
            }
        }
        return pixels;
    }
}
