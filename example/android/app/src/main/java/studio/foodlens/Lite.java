package studio.foodlens;

import android.content.Context;
import java.io.*;
import java.nio.*;
import java.util.*;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.gpu.GpuDelegate;
import org.tensorflow.lite.gpu.GpuDelegateFactory.Options;
import static studio.foodlens.Engine.*;

/** Create, run and release on the same thread, including when switching accelerators. */
final class Lite implements Engine.Backend {
    private final Interpreter rt;
    private final GpuDelegate gpu;
    private final Map<Integer,Object> outputs=new HashMap<>();
    private final float[][] values=new float[8][];
    private final FloatBuffer input=buffer(N*N*3);
    private final float[] rgb=new float[N*N*3];
    private static FloatBuffer buffer(int n){
        return ByteBuffer.allocateDirect(n*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }
    Lite(Context context,String mode) throws IOException {
        ByteBuffer model;
        try(InputStream f=context.getAssets().open("meal.tflite")){
            model=ByteBuffer.allocateDirect(f.available()).order(ByteOrder.nativeOrder());
            byte[] buf=new byte[65536];
            for(int n;(n=f.read(buf))>0;) model.put(buf,0,n);
            model.flip();
        }
        Interpreter.Options opts=new Interpreter.Options().setNumThreads(3);
        gpu=mode.startsWith("gpu") ? new GpuDelegate(new Options()
            .setSerializationParams(context.getCodeCacheDir().getAbsolutePath(),"foodseg512-v1-"+mode)
            .setInferencePreference(Options.INFERENCE_PREFERENCE_SUSTAINED_SPEED)
            .setPrecisionLossAllowed(mode.equals("gpu"))) : null;
        if(gpu!=null)opts.addDelegate(gpu);
        else opts.setUseXNNPACK(true);
        try {rt=new Interpreter(model,opts);}
        catch(RuntimeException|Error e){if(gpu!=null)gpu.close();throw e;}
        for(int i=0;i<values.length;i++){
            int length=rt.getOutputTensor(i).numElements();
            values[i]=new float[length];
            outputs.put(i,buffer(length));
        }
    }
    public void close(){try{rt.close();}finally{if(gpu!=null)gpu.close();}}
    public void run(Scan s,float[] pred,float[] proto,float threshold){
        long start=System.nanoTime();
        int j=0;
        for(int p:s.pixels){
            rgb[j++]=((p>>16)&255)/255f;
            rgb[j++]=((p>>8)&255)/255f;
            rgb[j++]=(p&255)/255f;
        }
        input.clear();input.put(rgb).flip();
        for(Object b:outputs.values())((FloatBuffer)b).clear();
        long t=System.nanoTime();
        rt.runForMultipleInputsOutputs(new Object[]{input},outputs);
        s.pre=(t-start)/1e6;s.infer=(System.nanoTime()-t)/1e6;
        for(int i=0;i<values.length;i++){FloatBuffer b=(FloatBuffer)outputs.get(i);b.rewind();b.get(values[i]);}
        unpack(pred,threshold);
        transpose(values[6],proto,M);
        transpose(values[7],s.features,128);
    }
    private static void transpose(float[] from,float[] to,int c){
        int n=from.length/c;
        for(int k=0;k<c;k++)for(int i=0;i<n;i++)to[k*n+i]=from[i*c+k];
    }
    // Raw YOLO heads contain 4 distributions of 16 bins, then 104 class logits.
    private void unpack(float[] p,float threshold){
        Arrays.fill(p,4*A,(4+C)*A,0f);
        int row=0;
        for(int level=0;level<3;level++){
            int stride=8<<level,width=N/stride;
            float[] head=values[level],coeff=values[level+3];
            for(int i=0;i<width*width;i++,row++){
                int off=i*(64+C),best=0;
                for(int c=1;c<C;c++)if(head[off+64+c]>head[off+64+best])best=c;
                float score=(float)(1/(1+Math.exp(-head[off+64+best])));
                if(!(score>threshold)||best==0||best==103)continue;
                p[(4+best)*A+row]=score;
                float l=distance(head,off),t=distance(head,off+16);
                float r=distance(head,off+32),b=distance(head,off+48);
                p[row]=(i%width+.5f+(r-l)/2)*stride;
                p[A+row]=(i/width+.5f+(b-t)/2)*stride;
                p[2*A+row]=(l+r)*stride;
                p[3*A+row]=(t+b)*stride;
                for(int k=0;k<M;k++)p[(4+C+k)*A+row]=coeff[M*i+k];
            }
        }
    }
    private static float distance(float[] v,int pos){
        float max=v[pos];
        for(int i=1;i<16;i++)max=Math.max(max,v[pos+i]);
        double sum=0,weighted=0;
        for(int i=0;i<16;i++){
            double x=Math.exp(v[pos+i]-max);
            sum+=x;weighted+=x*i;
        }
        return (float)(weighted/sum);
    }
}
