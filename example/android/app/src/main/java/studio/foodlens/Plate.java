package studio.foodlens;

import static java.lang.Math.*;
import java.util.*;

// Circular rim detector for near-overhead images. Coordinates relative to the square input.
final class Plate {
    static final int W=192,N=96;
    static final int[] step=new int[N];
    static final float[] cos=new float[N],sin=new float[N];
    static {for(int i=0;i<N;i++){cos[i]=(float)cos(i*PI*2/N);sin[i]=(float)sin(i*PI*2/N);step[i]=round(sin[i])*W+round(cos[i]);}}
    // Cache circular sample coordinates. Only integer translations change during search.
    static final int[] dx=new int[N*120],dy=new int[N*120];
    static {
        for(int r=0;r<120;r++)for(int k=0;k<N;k++){
            dx[r*N+k]=round(cos[k]*r);
            dy[r*N+k]=round(sin[k]*r);
        }
    }
    final float x,y,r,quality;
    Plate(float a,float b,float c,float q){x=a;y=b;r=c;quality=q;}
    Plate blend(Plate old){
        if(old==null||hypot(x-old.x,y-old.y)+abs(r-old.r)>.08)return this;
        return new Plate(old.x*.55f+x*.45f,old.y*.55f+y*.45f,old.r*.55f+r*.45f,quality);
    }
    static final class Detector {
    private final float[] gx=new float[W*W],gy=new float[W*W];
    private final int[] gray=new int[W*W];
    private static int pixel(int p){return (77*(p>>16&255)+150*(p>>8&255)+29*(p&255))>>8;}
    private Plate previous;
    private int age;
    Plate detect(int[] rgb){return detect(rgb,false);}
    Plate detect(int[] rgb,boolean track){
        int n=(int)sqrt(rgb.length);
        for(int y=0;y<W;y++)for(int x=0;x<W;x++){
            int u=max(1,(2*x+1)*n/(2*W)),v=max(1,(2*y+1)*n/(2*W)),i=v*n+u;
            gray[y*W+x]=(pixel(rgb[i])+pixel(rgb[i-1])+pixel(rgb[i-n])+pixel(rgb[i-n-1]))/4;
        }
        for(int y=2;y<W-2;y++)for(int x=2;x<W-2;x++){
            int i=y*W+x;
            gx[i]=(gray[i+1]+gray[i+2]-gray[i-1]-gray[i-2])*.5f;
            gy[i]=(gray[i+W]+gray[i+2*W]-gray[i-W]-gray[i-2*W])*.5f;
        }
        float best=0;int bx=0,by=0,br=0;
        if(track&&previous!=null&&age++<5){
            int px=round(previous.x*W),py=round(previous.y*W),pr=round(previous.r*W);
            for(int y=py-5;y<=py+5;y+=2)for(int x=px-5;x<=px+5;x+=2)
                for(int r=max(30,pr-5);r<=min(115,pr+5);r+=2){
                    float q=score(x,y,r,2);
                    if(q>best){best=q;bx=x;by=y;br=r;}
                }
            if(best>.51f)return previous=new Plate((float)bx/W,(float)by/W,(float)br/W,best);
        }
        previous=null;
        age=0;
        best=0;bx=by=br=0;
        for(int pass=0;pass<2;pass++){
            int step=pass==0?3:1, x0=pass==0?44:bx-4,x1=pass==0?148:bx+4;
            int y0=pass==0?44:by-4,y1=pass==0?148:by+4;
            int r0=pass==0?40:br-5,r1=pass==0?108:br+5;
            if(pass==1)best=0;
            for(int y=y0;y<=y1;y+=step)for(int x=x0;x<=x1;x+=step)
                for(int r=r0;r<=r1;r+=step){
                    float score=score(x,y,r,pass==0?4:1);
                    if(score>best){best=score;bx=x;by=y;br=r;}
                }
            if(br==0)return null;
        }
        if(best<.45f)return null;
        return previous=new Plate((float)bx/W,(float)by/W,(float)br/W,best);
    }
    // Search smaller rims across the whole frame. The usual single-plate scan
    // starts near the center and can miss the second place setting entirely.
    private Plate[] last={};
    private int refresh;
    Plate[] all(int[] rgb,boolean track){return all(rgb,track,1f);}
    Plate[] all(int[] rgb,boolean track,float aspect){
        // Multiple place settings can be much smaller after fitting a portrait preview.
        int minRadius=aspect<.75f?14:22;
        int inset=Math.round(W*(1-aspect)*.5f);
        Plate main=detect(rgb,track);
        List<Plate> hits=new ArrayList<>();
        if(main!=null)hits.add(main);
        boolean search=!track||last.length==0||refresh++%4==0;
        if(track){
            for(Plate old:last){
                Plate p=refine(round(old.x*W),round(old.y*W),round(old.r*W));
                if(p!=null)hits.add(p);
            }
            if(hits.isEmpty())search=true;
        }
        if(search){
            int margin=minRadius==22?24:16;
            for(int y=margin;y<=W-margin;y+=4)for(int x=inset+margin;x<=W-inset-margin;x+=4){
                int edge=min(min(x,W-x),min(y,W-y));
                float best=.39f;int radius=0;
                for(int r=minRadius;r<=min(66,edge+4);r+=2){
                    float q=score(x,y,r,4);
                    if(q>best){best=q;radius=r;}
                }
                if(radius==0)continue;
                boolean near=false;
                for(Plate hit:hits)if(hypot(hit.x*W-x,hit.y*W-y)<4&&abs(hit.r*W-radius)<4&&hit.quality>.68f){near=true;break;}
                if(near)continue;
                Plate p=refine(x,y,radius);
                if(p!=null)hits.add(p);
            }
        }
        hits.sort((a,b)->Float.compare(b.quality,a.quality));
        List<Plate> unique=new ArrayList<>();
        outer:for(Plate p:hits){
            for(Plate q:unique)if(hypot(p.x-q.x,p.y-q.y)<.98*(p.r+q.r))continue outer;
            unique.add(p);
            if(unique.size()==4)break;
        }
        // Order left-to-right within each row, keeping the previous order for small motions.
        unique.sort(Comparator.comparingDouble(p->p.y));
        for(int i=0;i<unique.size();){
            int end=i+1;
            while(end<unique.size()&&unique.get(end).y-unique.get(i).y<.13f)end++;
            unique.subList(i,end).sort(Comparator.comparingDouble(p->p.x));i=end;
        }
        if(track&&last.length==unique.size()){
            List<Plate> matched=new ArrayList<>(),rest=new ArrayList<>(unique);
            for(Plate old:last){
                Plate nearest=Collections.min(rest,Comparator.comparingDouble(p->hypot(p.x-old.x,p.y-old.y)));
                if(hypot(nearest.x-old.x,nearest.y-old.y)>.12)break;
                matched.add(nearest);rest.remove(nearest);
            }
            if(rest.isEmpty())unique=matched;
        }
        return last=unique.toArray(new Plate[0]);
    }
    private Plate refine(int x0,int y0,int r0){
        float best=.52f;Plate hit=null;
        for(int y=y0-3;y<=y0+3;y++)for(int x=x0-3;x<=x0+3;x++)
            for(int r=max(13,r0-3);r<=min(115,r0+3);r++){
                float q=score(x,y,r,1);
                if(q>best){best=q;hit=new Plate((float)x/W,(float)y/W,(float)r/W,q);}
            }
        return hit;
    }
    private float score(int x,int y,int r,int stride){
        float pos=0,neg=0;int valid=0,hit=0,arc=0;
        for(int k=0;k<N;k+=stride){
            float a=cos[k],b=sin[k];int u=x+dx[r*N+k],v=y+dy[r*N+k];
            if(u<3||v<3||u>=W-3||v>=W-3)continue;
            valid++;
            float best=0;
            for(int j=-1;j<=1;j++){
                int i=v*W+u+j*step[k];
                float normal=gx[i]*a+gy[i]*b;
                float q=abs(normal)-.85f*abs(gx[i]*b-gy[i]*a);
                if(q>abs(best))best=copySign(q,normal);
            }
            if(abs(best)<16){
                if(stride==4&&valid-hit>11)return 0;
                continue;
            }
            hit++;arc|=1<<(k/12);
            float value=min(1,(abs(best)-8)/42);
            if(best>0)pos+=value;else neg+=value;
        }
        if(valid*stride<56||hit<valid*.52||Integer.bitCount(arc)<6)return 0;
        return (max(pos,neg)+.22f*min(pos,neg))/(valid*.65f+.35f*N/stride)*(.64f+.50f*r/96);
    }
}
}
