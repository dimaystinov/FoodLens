package studio.foodlens;

import java.io.*;
import java.util.*;

// A compact multiclass linear head. Training and scoring use the same normalized ROI features.
final class Personal {
    static final int C=128,D=2*C,OLD_MAGIC=0x464c0201,MAGIC=0x464c0202;
    final int labels;
    Personal(){this(Meal.BUILTIN);}
    Personal(int labels){
        this.labels=labels;
        weights=new float[labels][D];seen=new boolean[labels];
    }
    static final class Sample {
        final float[] x;
        final int y;
        Sample(float[] x,int y){this.x=x;this.y=y;}
    }
    final float[][] weights;
    final List<Sample> samples=new ArrayList<>();
    final boolean[] seen;
    static float dot(float[] a,float[] b){
        float s=0;for(int j=0;j<D;j++)s+=a[j]*b[j];return s;
    }
    static float[] pool(float[] fmap,int[] mask,int id){
        float[] x=new float[D];
        int n=0;
        for(int i=0;i<mask.length;i++)if(mask[i]==id){
            int k=(i/128/4)*32+(i%128)/4;
            n++;
            for(int j=0;j<C;j++){float v=fmap[j*1024+k];x[j]+=v;x[C+j]+=v*v;}
        }
        if(n==0)return null;
        for(int j=0;j<C;j++){
            x[j]/=n;x[C+j]=(float)Math.sqrt(Math.max(0,x[C+j]/n-x[j]*x[j]));
        }
        double norm=Math.sqrt(dot(x,x));
        if(norm<1e-8)return null;
        for(int j=0;j<D;j++)x[j]/=norm;
        return x;
    }
    void add(float[] x,int id){
        if(x==null||id<1||id>labels)throw new IllegalArgumentException();
        samples.add(new Sample(x,id-1));seen[id-1]=true;
    }
    void fit(){
        if(samples.isEmpty())throw new IllegalStateException("Нет размеченных объектов");
        for(float[] row:weights)Arrays.fill(row,0f);
        List<Sample> order=new ArrayList<>(samples);
        Random random=new Random(17);
        double[] scores=new double[labels];
        for(int epoch=0;epoch<36;epoch++){
            Collections.shuffle(order,random);
            for(Sample s:order){
                double max=-Double.MAX_VALUE,sum=0;
                for(int c=0;c<labels;c++){scores[c]=dot(s.x,weights[c]);max=Math.max(max,scores[c]);}
                for(int c=0;c<labels;c++)sum+=scores[c]=Math.exp(scores[c]-max);
                for(int c=0;c<labels;c++){
                    float step=(float)(.85/(1+epoch*.04)*((c==s.y?1:0)-scores[c]/sum));
                    for(int j=0;j<D;j++)weights[c][j]+=step*s.x[j];
                }
            }
        }
    }
    int predict(float[] x,int fallback){
        if(x==null)return fallback;
        int best=-1;float top=-Float.MAX_VALUE,runner=top;
        for(int c=0;c<labels;c++){
            float v=dot(x,weights[c]);
            if(v>top){runner=top;top=v;best=c;}else if(v>runner)runner=v;
        }
        if(best<0||!seen[best]||top-runner<.45)return fallback;
        float sim=-1;int match=-1;
        for(Sample s:samples){
            float d=dot(s.x,x);if(d>sim){sim=d;match=s.y;}
        }
        return sim>=.92&&match==best?best+1:fallback;
    }
    void write(File f)throws IOException{
        File tmp=new File(f.getPath()+".part");
        try(DataOutputStream d=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))){
            d.writeInt(MAGIC);d.writeInt(labels);d.writeInt(samples.size());
            for(float[] w:weights)for(float v:w)d.writeFloat(v);
            for(Sample s:samples){d.writeInt(s.y+1);for(float v:s.x)d.writeFloat(v);}
        }
        if(!tmp.renameTo(f))throw new IOException("model");
    }
    static Personal read(File f)throws IOException{
        return read(f,Meal.BUILTIN);
    }
    static Personal read(File f,int available)throws IOException{
        Personal p;
        try(DataInputStream d=new DataInputStream(new BufferedInputStream(new FileInputStream(f)))){
            int magic=d.readInt();
            int size=magic==OLD_MAGIC?Meal.BUILTIN:magic==MAGIC?d.readInt():0;
            if(size<Meal.BUILTIN||size>available)throw new IOException("Version or missing labels");
            p=new Personal(size);
            int n=d.readInt();
            for(float[] w:p.weights)for(int j=0;j<D;j++)w[j]=d.readFloat();
            for(int i=0;i<n;i++){
                int id=d.readInt();float[] x=new float[D];
                for(int j=0;j<D;j++)x[j]=d.readFloat();p.add(x,id);
            }
        }
        return p;
    }
}
