package studio.foodlens;

import java.util.*;
import static java.lang.Math.*;

/** Match regions between the original 512 px frame and a centered 320 px view. */
final class MultiScale {
    static final int SIDE=320, OFFSET=(Engine.N-SIDE)/2;
    private static final int S=Engine.S;
    private final List<Region> regions=new ArrayList<>();

    static int[] smaller(int[] rgb){
        int[] out=new int[rgb.length];
        Arrays.fill(out,0xff727272);
        for(int y=0;y<SIDE;y++){
            int src=(2*y+1)*Engine.N/(2*SIDE)*Engine.N;
            int dest=(OFFSET+y)*Engine.N+OFFSET;
            for(int x=0;x<SIDE;x++)out[dest+x]=rgb[src+(2*x+1)*Engine.N/(2*SIDE)];
        }
        return out;
    }
    private static final class Region {
        final int label;
        final boolean small;
        final float score;
        float confidence;
        final BitSet mask=new BitSet(S*S);
        Region(int label,boolean small,float score){this.label=label;this.small=small;this.score=score;}
        float overlap(Region other){
            BitSet shared=(BitSet)mask.clone();
            shared.and(other.mask);
            int common=shared.cardinality();
            return (float)common/(mask.cardinality()+other.mask.cardinality()-common);
        }
    }

    void collect(Engine.Scan scan,List<Engine.Box> boxes,boolean small){
        Region[] hits=new Region[boxes.size()+1];
        for(int i=1;i<hits.length;i++){
            Engine.Box b=boxes.get(i-1);
            hits[i]=new Region(b.id,small,b.conf);
        }
        for(int i=0;i<scan.instances.length;i++){
            int index=small?project(i/S)*S+project(i%S):i;
            int id=scan.instances[index];
            if(id!=0)hits[id].mask.set(i);
        }
        for(int i=1;i<hits.length;i++)if(hits[i].mask.cardinality()>=5)regions.add(hits[i]);
    }

    private static int project(int x){return OFFSET/4+(2*x+1)*SIDE/(2*Engine.N);}

    void combine(Engine.Scan out,Personal local){
        // A weak single-view proposal must be corroborated at the same location.
        for(Region a:regions){
            float support=0;
            for(Region b:regions)if(a.small!=b.small&&a.label==b.label&&a.overlap(b)>.2f)
                support=max(support,b.score);
            a.confidence=.7f*a.score+.3f*min(support,a.score);
        }
        regions.sort((a,b)->Float.compare(b.confidence,a.confidence));
        List<Region> accepted=new ArrayList<>();
        Arrays.fill(out.instances,0);
        candidate:for(Region a:regions){
            if(a.confidence<=out.cutoff||accepted.size()>=out.maxObjects)break;
            for(Region b:accepted)if(a.overlap(b)>(a.label==b.label?.35f:.65f))continue candidate;
            int instance=accepted.size()+1;
            BitSet mask=a.mask;
            int count=0;
            for(int i=mask.nextSetBit(0);i>=0;i=mask.nextSetBit(i+1))if(out.instances[i]==0)count++;
            if(count<5)continue;
            accepted.add(a);
            for(int i=mask.nextSetBit(0);i>=0;i=mask.nextSetBit(i+1))if(out.instances[i]==0)out.instances[i]=instance;
            // Keep the frame, extracted features and training contours in one coordinate system.
            int id=local==null?a.label:local.predict(Personal.pool(out.features,out.instances,instance),a.label);
            out.instanceScores.put(instance,a.confidence);
            out.personal[id]|=id!=a.label;
            out.rawScores[a.label]=max(out.rawScores[a.label],a.confidence);
            out.scores[id]=max(out.scores[id],a.confidence);
            for(int i=mask.nextSetBit(0);i>=0;i=mask.nextSetBit(i+1))if(out.instances[i]==instance){
                out.raw[i]=a.label;out.ids[i]=id;
            }
        }
    }
}
