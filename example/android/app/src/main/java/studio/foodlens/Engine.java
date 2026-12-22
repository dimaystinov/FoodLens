package studio.foodlens;

import ai.onnxruntime.*;
import java.io.*;
import java.nio.*;
import java.util.*;
import static java.lang.Math.*;

final class Engine implements AutoCloseable {
    static final int N=512,S=N/4,A=5376, M=32, C=104;
    volatile float threshold=.39f,iou=.50f;
    volatile int limit=48;
    volatile Personal head;
    TrayHead trayHead;
    volatile boolean traysEnabled=true;
    volatile boolean personalized=true,multiScale;
    private final Plate.Detector detector=new Plate.Detector();
    private final float[] pred=new float[(4+C+M)*A], proto=new float[M*S*S];
    private final float[] accum=new float[S*S];
    interface Backend {
        void run(Scan scan,float[] pred,float[] proto,float threshold);
        void close();
    }
    private final Backend backend;
    private final OrtEnvironment env;
    private final OrtSession session;
    private final FloatBuffer data;
    Engine(Backend b){backend=b; session=null; env=null; data=null;}
    Engine(InputStream in) throws Exception {
        backend=null;
        env=OrtEnvironment.getEnvironment();
        data=ByteBuffer.allocateDirect(N*N*3*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        try(OrtSession.SessionOptions o=new OrtSession.SessionOptions(); InputStream stream=in){
            o.setIntraOpNumThreads(3); o.setInterOpNumThreads(1);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] buf=new byte[32768];
            for(int n;(n=stream.read(buf))>0;)bytes.write(buf,0,n);
            session=env.createSession(bytes.toByteArray(),o);
        }
    }
    public void close() throws OrtException {
        try{if(backend!=null)backend.close();else session.close();}
        finally{if(trayHead!=null)trayHead.close();}
    }
    static final class Scan {
        final int[] pixels;
        final int[] ids=new int[S*S], raw=new int[S*S], instances=new int[S*S];
        final boolean[] personal;
        final float[] features=new float[128*1024];
        final float[] scores, rawScores=new float[Meal.BUILTIN+1];
        String mode;
        float cutoff,nms;
        int maxObjects;
        boolean trained,multiScale,tray;
        Plate[] foodCenters={};
        String model(){return tray?"FoodSeg103-v8n-512-UNIMIB":"FoodSeg103-v8n-512";}
        void setRims(Plate[] rims){
            plates=tray?TrayHead.refine(rims,foodCenters):rims;
            plate=plates.length>0?plates[0]:null;
        }
        long ms; double pre,infer,post;
        Plate plate;Plate[] plates={};boolean camera;
        float previewAspect;
        final Map<Integer,Float> instanceScores=new HashMap<>();
        // A scene keeps distinct instances. A Meal groups ingredients for one portion only.
        static final class ObjectMask {
            int id,instance,x,y,count;
            float confidence;
            float cx(){return (x/(float)count+.5f)/S;}
            float cy(){return (y/(float)count+.5f)/S;}
            int plate(Plate[] plates){
                int best=-1;double distance=1;
                for(int i=0;i<plates.length;i++){
                    Plate p=plates[i];
                    double d=hypot(cx()-p.x,cy()-p.y)/p.r;
                    if(d<distance){distance=d;best=i;}
                }
                return best;
            }
        }
        void portrait(float aspect){
            previewAspect=aspect;
            for(int i=0;i<ids.length;i++)if(abs((i%S+.5f)/S-.5f)>aspect*.5f)
                instances[i]=ids[i]=raw[i]=0;
        }
        List<ObjectMask> objects(){
            Map<Integer,ObjectMask> objects=new LinkedHashMap<>();
            for(int i=0;i<ids.length;i++){
                if(ids[i]==0)continue;
                int key=instances[i];
                ObjectMask m=objects.computeIfAbsent(key,k->new ObjectMask());
                m.instance=key;m.id=ids[i];m.x+=i%S;m.y+=i/S;m.count++;
            }
            List<ObjectMask> visible=new ArrayList<>(objects.values());
            visible.removeIf(m->m.count<5);
            for(ObjectMask m:visible)m.confidence=instanceScores.getOrDefault(m.instance,scores[m.id]);
            visible.sort((a,b)->Integer.compare(b.count,a.count));
            return visible;
        }
        Scan(int[] p){this(p,Meal.BUILTIN);}
        Scan(int[] p,int labels){pixels=p;personal=new boolean[labels+1];scores=new float[labels+1];}
        Meal portion(float cx,float cy,float radius){
            return portion(cx,cy,radius,ids,scores);
        }
        Meal original(float cx,float cy,float radius){
            return portion(cx,cy,radius,raw,rawScores);
        }
        // A grazing overlap with an adjacent dish does not put its food on this
        // plate. Count each connected region separately, even for equal labels.
        int[] forPlate(int[] source,float cx,float cy,float radius){
            if(!tray)return source;
            int[] balance=new int[maxObjects+1];
            double r=radius*S;
            for(int i=0;i<instances.length;i++){
                int part=instances[i];
                if(part==0)continue;
                double dx=i%S+.5-cx*S,dy=i/S+.5-cy*S;
                balance[part]+=dx*dx+dy*dy<=r*r?1:-1;
            }
            int[] selected=new int[source.length];
            for(int i=0;i<instances.length;i++)if(balance[instances[i]]>0)selected[i]=source[i];
            return selected;
        }
        private Meal portion(float cx,float cy,float radius,int[] ids,float[] scores){
            ids=forPlate(ids,cx,cy,radius);
            int[] count=new int[scores.length];
            double r=radius*S;
            for(int i=0;i<ids.length;i++){
                double dx=i%S+.5-cx*S,dy=i/S+.5-cy*S;
                if(dx*dx+dy*dy<=r*r)count[ids[i]]++;
            }
            Meal out=new Meal();
            for(int i=1;i<count.length;i++)if(count[i]>=max(5,PI*r*r*.002))
                out.items.add(new Meal.Item(i,count[i]/(PI*r*r),scores[i]));
            out.items.sort((a,b)->Double.compare(b.fraction,a.fraction));
            return out;
        }
    }
    Scan run(int[] pixels) throws OrtException {return run(pixels,true);}
    Scan run(int[] pixels,boolean findRim) throws OrtException {return run(pixels,findRim,traysEnabled);}
    Scan run(int[] pixels,boolean findRim,boolean withTrays) throws OrtException {
        long t=System.nanoTime();
        Personal classifier=personalized?head:null;
        Scan scan=new Scan(pixels,classifier==null?Meal.BUILTIN:classifier.labels);
        float cutoff=threshold;
        scan.cutoff=cutoff;scan.nms=iou;scan.maxObjects=limit;
        scan.trained=classifier!=null;
        scan.multiScale=multiScale;
        if(scan.multiScale){
            MultiScale merge=new MultiScale();
            float floor=cutoff*.4f;
            merge.collect(scan,detect(scan,floor,null,true),false);
            Scan small=new Scan(MultiScale.smaller(pixels));
            small.nms=scan.nms;small.maxObjects=scan.maxObjects;
            merge.collect(small,detect(small,floor,null,true),true);
            scan.pre+=small.pre;scan.infer+=small.infer;
            merge.combine(scan,classifier);
        }else detect(scan,cutoff,classifier,false);
        if(withTrays&&trayHead!=null)trayHead.apply(scan,classifier);
        if(findRim)scan.setRims(detector.all(pixels,false));
        double total=(System.nanoTime()-t)/1e6;
        scan.ms=round(total);
        scan.post=max(0,total-scan.pre-scan.infer);
        return scan;
    }
    private void runOnnx(Scan scan,long t) throws OrtException {
        data.clear();
        for(int shift=16;shift>=0;shift-=8)
            for(int p:scan.pixels)data.put(((p>>shift)&255)/255f);
        data.flip();long normalized=System.nanoTime();
        try(OnnxTensor x=OnnxTensor.createTensor(env,data,new long[]{1,3,N,N});
            OrtSession.Result out=session.run(Collections.singletonMap("images",x))){
            long complete=System.nanoTime();
            scan.pre=(normalized-t)/1e6;
            scan.infer=(complete-normalized)/1e6;
            ((OnnxTensor)out.get(0)).getFloatBuffer().get(pred);
            ((OnnxTensor)out.get(1)).getFloatBuffer().get(proto);
            ((OnnxTensor)out.get(2)).getFloatBuffer().get(scan.features);
        }
    }
    static final class Box {
        int idx,id; float conf,l,t,r,b;
        Box(int idx,int id,float conf,float[] p){
            this.idx=idx;this.id=id;this.conf=conf;
            float x=p[idx]/4,y=p[A+idx]/4,w=p[A*2+idx]/8,h=p[A*3+idx]/8;
            l=x-w;t=y-h;r=x+w;b=y+h;
        }
        boolean duplicate(Box q,float iou){
            float overlap=max(0,min(r,q.r)-max(l,q.l))*max(0,min(b,q.b)-max(t,q.t));
            return overlap>(id==q.id?iou:.8)*((r-l)*(b-t)+(q.r-q.l)*(q.b-q.t)-overlap);
        }
    }
    private List<Box> detect(Scan scan,float threshold,Personal local,boolean masksOnly)throws OrtException{
        if(backend!=null)backend.run(scan,pred,proto,threshold);
        else runOnnx(scan,System.nanoTime());
        float[] p=pred;
        List<Box> all=new ArrayList<>(),keep=new ArrayList<>();
        for(int i=0;i<A;i++){
            int id=0;float best=threshold;
            for(int j=0;j<C;j++)if(p[(4+j)*A+i]>best){best=p[(4+j)*A+i];id=j;}
            if(id>0&&id<103)all.add(new Box(i,id,best,p));
        }
        all.sort((a,b)->Float.compare(b.conf,a.conf));
        candidate:for(Box b:all){
            for(Box prev:keep)if(b.duplicate(prev,scan.nms))continue candidate;
            // Adapted from Ultralytics yolo-flutter-app Segmenter.kt,
            // generateCombinedMaskImage (NCHW path), AGPL-3.0.
            int left=max(0,round(b.l)),right=min(S,round(b.r));
            int top=max(0,round(b.t)),bottom=min(S,round(b.b));
            if(left>=right||top>=bottom)continue;
            keep.add(b);
            for(int y=top;y<bottom;y++)Arrays.fill(accum,y*S+left,y*S+right,0f);
            for(int k=0;k<M;k++){
                float coefficient=p[(4+C+k)*A+b.idx];
                int plane=k*S*S;
                for(int y=top;y<bottom;y++){
                    int row=y*S;
                    for(int x=left;x<right;x++)accum[row+x]+=coefficient*proto[plane+row+x];
                }
            }
            int instance=keep.size();
            for(int y=top;y<bottom;y++)for(int x=left;x<right;x++){
                int i=y*S+x;
                if(scan.instances[i]==0&&accum[i]>0)scan.instances[i]=instance;
            }
            if(masksOnly){
                if(keep.size()>=scan.maxObjects)break;
                continue;
            }
            int id=local==null?b.id:local.predict(Personal.pool(scan.features,scan.instances,instance),b.id);
            scan.instanceScores.put(instance,b.conf);
            scan.personal[id]|=id!=b.id;
            scan.rawScores[b.id]=max(scan.rawScores[b.id],b.conf);
            scan.scores[id]=max(scan.scores[id],b.conf);
            for(int y=top;y<bottom;y++)for(int x=left;x<right;x++){
                int i=y*S+x;if(scan.instances[i]==instance){scan.ids[i]=id;scan.raw[i]=b.id;}
            }
            if(keep.size()>=scan.maxObjects)break;
        }
        return keep;
    }
}
