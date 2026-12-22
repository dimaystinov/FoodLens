package studio.foodlens;

import java.io.*;
import java.util.*;

public class CustomCheck {
    public static void main(String[] args)throws Exception{
        int custom=130;
        Meal.Food[] db=new Meal.Food[custom+1];
        Meal.Food bar=new Meal.Food(UUID.randomUUID().toString(),"Батончик",75,new double[]{320,10.5,Double.NaN,0});
        db[custom]=Meal.Food.parse(bar.row());
        assert bar.row().equals(db[custom].row());
        Engine.Scan frame=new Engine.Scan(new int[512*512],custom);
        for(int y=40;y<90;y++)for(int x=40;x<90;x++){
            int k=y*128+x;
            frame.ids[k]=custom;
            frame.instances[k]=1;
        }
        Meal meal=frame.portion(.5f,.5f,.4f);
        double[] totals=meal.totals(db,26);
        assert totals[0]==240&&totals[1]==7.875&&Double.isNaN(totals[2])&&totals[3]==0&&totals[4]==75;
        meal.items.get(0).manual=150;
        assert meal.totals(db,22)[0]==480;
        List<Polygons.Shape> shapes=Polygons.trace(frame,meal,.5f,.5f,.4f);
        assert shapes.size()==1&&shapes.get(0).row().startsWith("129 ");
        File model=File.createTempFile("personal",".bin");
        try{
            Personal head=new Personal(custom);
            float[] x=new float[Personal.D];x[0]=1;
            head.add(x,custom);head.fit();head.write(model);
            assert Personal.read(model,custom).predict(x,1)==custom;
            try{Personal.read(model);throw new AssertionError("Missing classes");}catch(IOException expected){}
            try(DataOutputStream out=new DataOutputStream(new FileOutputStream(model))){
                out.writeInt(Personal.OLD_MAGIC);out.writeInt(0);out.write(new byte[Meal.BUILTIN*Personal.D*4]);
            }
            assert Personal.read(model,custom).labels==Meal.BUILTIN;
        }finally{model.delete();}
        System.out.println("Custom product, serving, partial totals, polygons and model compatibility OK");
    }
}
