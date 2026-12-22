package studio.foodlens;

import ai.onnxruntime.*;
import java.io.*;
import java.nio.*;
import java.util.*;
import static java.lang.Math.*;

/** Frozen YOLO neck -> learned per-pixel decoder and a scene classifier. No image IDs or reference data. */
final class TrayHead implements AutoCloseable {
    private static final int W=64, N=W*W;
    private final OrtEnvironment env=OrtEnvironment.getEnvironment();
    private final OrtSession session;
    private final int[] ids;
    private final float[] probabilities;
    private final FloatBuffer input=FloatBuffer.allocate(128*1024);

    TrayHead(InputStream model)throws IOException,OrtException{
        try(InputStream in=model;OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
            options.setIntraOpNumThreads(2);options.setInterOpNumThreads(1);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] buf=new byte[32768];
            for(int n;(n=in.read(buf))>0;)bytes.write(buf,0,n);
            session=env.createSession(bytes.toByteArray(),options);
        }
        String[] mapping=session.getMetadata().getCustomMetadata().get("ids").split(",");
        ids=new int[mapping.length];
        for(int i=0;i<ids.length;i++)ids[i]=Integer.parseInt(mapping[i]);
        probabilities=new float[N*ids.length];
    }
    public void close()throws OrtException{session.close();}

    // Overlay only when the scene classifier recognises a tray. Keep the base model
    // intact for ordinary photos and for the paired comparison.
    boolean apply(Engine.Scan s,Personal personal)throws OrtException{
        long start=System.nanoTime();
        input.clear();input.put(s.features);input.flip();
        try(OnnxTensor x=OnnxTensor.createTensor(env,input,new long[]{1,128,32,32});
            OrtSession.Result out=session.run(Collections.singletonMap("features",x))){
            s.infer+=(System.nanoTime()-start)/1e6;
            float scene=((OnnxTensor)out.get(1)).getFloatBuffer().get();
            if(!(scene>=.85f))return false;
            ((OnnxTensor)out.get(0)).getFloatBuffer().get(probabilities);
        }
        return decode(s,personal);
    }

    private static final class Region {
        final int label;
        final int[] pixels;
        final float x,y,confidence;
        Region(int id,int[] queue,int n,float score){
            label=id;pixels=Arrays.copyOf(queue,n);confidence=score;
            int sx=0,sy=0;
            for(int p:pixels){sx+=p%W;sy+=p/W;}
            x=(sx/(float)n+.5f)/W;y=(sy/(float)n+.5f)/W;
        }
    }
    private boolean decode(Engine.Scan s,Personal local){
        int[] labels=new int[N],queue=new int[N];
        for(int i=0;i<N;i++){
            int top=0;
            for(int c=1;c<ids.length;c++)if(probabilities[c*N+i]>probabilities[top*N+i])top=c;
            if(probabilities[top*N+i]>=max(.28f,s.cutoff*.72f))labels[i]=top;
        }
        List<Region> regions=new ArrayList<>();
        for(int i=0;i<N;i++){
            int c=labels[i];
            if(c==0)continue;
            labels[i]=0;queue[0]=i;int n=1;
            float total=0;
            for(int j=0;j<n;j++){
                int p=queue[j];
                total+=probabilities[c*N+p];
                for(int y=max(0,p/W-1);y<=min(W-1,p/W+1);y++)
                    for(int x=max(0,p%W-1);x<=min(W-1,p%W+1);x++){
                        int k=y*W+x;
                        if(labels[k]==c){labels[k]=0;queue[n++]=k;}
                    }
            }
            if(n>=12&&total/n>=max(.50f,s.cutoff))regions.add(new Region(ids[c],queue,n,total/n));
        }
        if(regions.isEmpty())return false;
        regions.sort((a,b)->Integer.compare(b.pixels.length,a.pixels.length));
        s.instanceScores.clear();
        Arrays.fill(s.raw,0);Arrays.fill(s.ids,0);Arrays.fill(s.instances,0);
        Arrays.fill(s.rawScores,0);Arrays.fill(s.scores,0);Arrays.fill(s.personal,false);
        int instance=0;
        for(Region part:regions){
            int label=part.label;
            // Non-catalogue food can locate a dish but never gets a fictitious food ID.
            if(label<1||instance>=s.maxObjects)continue;
            instance++;
            for(int p:part.pixels){
                int k=p/W*256+(p%W)*2;
                s.instances[k]=s.instances[k+1]=s.instances[k+128]=s.instances[k+129]=instance;
            }
            int id=local==null?label:local.predict(Personal.pool(s.features,s.instances,instance),label);
            s.rawScores[label]=max(s.rawScores[label],part.confidence);
            s.scores[id]=max(s.scores[id],part.confidence);
            s.instanceScores.put(instance,part.confidence);
            s.personal[id]|=label!=id;
            for(int p:part.pixels){
                int k=p/W*256+(p%W)*2;
                for(int j=k;j<=k+128;j+=128){
                    s.raw[j]=s.raw[j+1]=label;s.ids[j]=s.ids[j+1]=id;
                }
            }
        }
        s.tray=true;
        s.foodCenters=centers(regions);
        return true;
    }

    // Group adjoining portions. Bread, packaged desserts and loose fruit can be on
    // the tray itself, so they cannot create a large plate by themselves.
    private static final class Group {
        float x,y;int count;
        boolean bowl;
        void add(Region p){
            int n=p.pixels.length;
            x=(x*count+p.x*n)/(count+n);y=(y*count+p.y*n)/(count+n);count+=n;
        }
    }
    private static Plate[] centers(List<Region> regions){
        ArrayList<Group> groups=new ArrayList<>();
        for(Region p:regions){
            if(p.pixels.length<25||p.label==-2||p.label==7||p.label==58||p.label==25||p.label==44||p.label==29)continue;
            boolean bowl=p.label==102||p.label==38;
            Group best=null;double distance=.24;
            for(Group g:groups){
                double d=hypot(g.x-p.x,g.y-p.y);
                if(d<distance&&(d<.14||(!bowl&&!g.bowl))){best=g;distance=d;}
            }
            if(best==null){best=new Group();best.bowl=bowl;groups.add(best);}
            best.add(p);
        }
        ArrayList<Plate> result=new ArrayList<>();
        for(Group g:groups){
            float r=g.bowl?.135f:min(.31f,max(.175f,(float)sqrt(g.count/(PI*N))+.059f));
            result.add(new Plate(g.x,g.y,r,.28f));
            if(result.size()>=4)break;
        }
        return result.toArray(new Plate[0]);
    }

    static Plate[] refine(Plate[] rims,Plate[] centers){
        if(centers.length==0)return rims;
        ArrayList<Plate> out=new ArrayList<>();
        Set<Plate> used=new HashSet<>();
        for(Plate seed:centers){
            Plate best=seed;double distance=seed.r*.69;
            for(Plate p:rims){
                if(used.contains(p)||p.r<seed.r*.68||p.r>seed.r*1.6)continue;
                double d=hypot(p.x-seed.x,p.y-seed.y)+.4*abs(p.r-seed.r);
                if(d<distance){best=p;distance=d;}
            }
            used.add(best);out.add(best);
        }
        out.sort(Comparator.comparingDouble(p->p.y));
        for(int i=0;i<out.size();){
            int end=i+1;
            while(end<out.size()&&out.get(end).y-out.get(i).y<.13f)end++;
            out.subList(i,end).sort(Comparator.comparingDouble(p->p.x));i=end;
        }
        return out.toArray(new Plate[0]);
    }
}
