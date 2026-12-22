package studio.foodlens;

import java.util.Arrays;

public final class HistoryCheck {
    private static Meal meal(int id,double score){
        Meal meal=new Meal();
        meal.items.add(new Meal.Item(id,.2,score));
        return meal;
    }
    public static void main(String[] args){
        RecognitionHistory history=new RecognitionHistory();
        Engine.Scan plate=new Engine.Scan(new int[512*512]);
        Arrays.fill(plate.pixels,0xff444444);
        Engine.Scan same=new Engine.Scan(plate.pixels.clone());
        Meal first=meal(66,.44);
        assert !history.retain(null,new Meal(),plate,first,100);
        assert history.checking&&first.items.isEmpty();
        Meal next=meal(66,.42);
        assert !history.retain(plate,first,same,next,250);
        assert next.items.size()==1&&!history.checking;
        assert history.retain(same,next,plate,new Meal(),450);
        assert history.retain(same,next,plate,new Meal(),1100);
        assert !history.retain(same,next,plate,new Meal(),1400);
        history.reset();
        Meal prior=meal(66,.84);
        assert !history.retain(null,new Meal(),plate,prior,1500);
        // Brief single-frame false positive next to an already confirmed item.
        Meal mixed=meal(12,.41);mixed.items.add(new Meal.Item(66,.2,.39));
        assert !history.retain(plate,prior,same,mixed,1700);
        assert mixed.items.size()==1&&mixed.items.get(0).id==66;
        Engine.Scan changed=new Engine.Scan(plate.pixels.clone());
        Arrays.fill(changed.pixels,0xffffffff);
        assert !history.retain(same,mixed,changed,new Meal(),1850);
        history.reset();
        assert !history.retain(null,new Meal(),plate,prior,2000);
        // Removing only one small food item must also invalidate the old frame.
        Arrays.fill(plate.ids,0,128,66);
        Arrays.fill(same.pixels,0,512*4,0xffdddddd);
        assert !history.retain(plate,prior,same,new Meal(),2200);
        history.reset();
        assert !history.retain(null,new Meal(),plate,prior,2300);
        same.cutoff=.9f;
        assert !history.retain(plate,prior,same,new Meal(),2500);
        System.out.println("Live confirmation, dropout, timeout, scene and region changes OK");
    }
}
