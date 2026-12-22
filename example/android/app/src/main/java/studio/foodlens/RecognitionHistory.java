package studio.foodlens;

import java.util.*;

/** Live preview only. Never transfer an old contour onto a different photograph. */
final class RecognitionHistory {
    static final long HOLD_MS=1100;
    private static final long CONFIRM_MS=1100;
    private final Set<Integer> pending=new HashSet<>();
    private long observed,accepted;
    private boolean initialized;
    boolean held,checking;

    void reset(){pending.clear();initialized=held=checking=false;}

    private static int distance(int a,int b){
        return Math.abs((a>>16&255)-(b>>16&255))+Math.abs((a>>8&255)-(b>>8&255))+Math.abs((a&255)-(b&255));
    }

    private static boolean similar(Engine.Scan prev,Engine.Scan next){
        if(prev==null||prev.multiScale!=next.multiScale||prev.cutoff!=next.cutoff||
            prev.nms!=next.nms||prev.maxObjects!=next.maxObjects||prev.trained!=next.trained)return false;
        // Check the scene and each visible food region. A plate can stay while a food is removed.
        int[] sum=new int[prev.scores.length],n=new int[sum.length];
        int total=0;
        for(int i=0;i<prev.ids.length;i++){
            int p=(i/128*4+2)*512+i%128*4+2;
            int diff=distance(prev.pixels[p],next.pixels[p]);
            total+=diff;
            int id=prev.ids[i];sum[id]+=diff;n[id]++;
        }
        if(total>prev.ids.length*3*24)return false;
        for(int id=1;id<n.length;id++)if(n[id]>=10&&sum[id]>n[id]*3*42)return false;
        return true;
    }

    // True keeps the last coherent frame, including its original masks, features and portion.
    boolean retain(Engine.Scan prev,Meal prior,Engine.Scan next,Meal incoming,long now){
        boolean stable=initialized&&now-accepted<HOLD_MS&&similar(prev,next);
        if(!stable||now-observed>CONFIRM_MS)pending.clear();
        Map<Integer,Integer> order=new HashMap<>();
        if(stable)for(Meal.Item old:prior.items)order.put(old.source,order.size());
        Set<Integer> seen=new HashSet<>();
        checking=false;
        for(Iterator<Meal.Item> it=incoming.items.iterator();it.hasNext();){
            Meal.Item item=it.next();
            seen.add(item.source);
            if(item.score<.60&&!order.containsKey(item.source)&&!pending.contains(item.source)){
                it.remove();checking=true;
            }
        }
        pending.clear();pending.addAll(seen);observed=now;
        held=stable&&!seen.containsAll(order.keySet());
        if(!held){
            incoming.items.sort(Comparator.comparingInt(i->order.getOrDefault(i.source,Integer.MAX_VALUE)));
            if(stable)for(Meal.Item item:incoming.items){
                Integer j=order.get(item.source);
                if(j!=null)item.fraction=.65*prior.items.get(j).fraction+.35*item.fraction;
            }
            accepted=now;initialized=true;
        }
        return held;
    }
}
