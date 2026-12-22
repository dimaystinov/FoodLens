package studio.foodlens;

import java.io.*;
import java.util.*;

// Evaluate the same ground-truth portions at whole-frame and individual plate scale.
public final class CropCheck {
    public static void main(String[] args)throws Exception{
        try(Engine engine=new Engine(new FileInputStream("assets/meal.onnx"));
            DataInputStream in=new DataInputStream(new BufferedInputStream(System.in))){
            engine.threshold=.35f;engine.iou=.55f;engine.multiScale=true;engine.limit=48;
            int[] rgb=new int[512*512];
            for(int n=in.readInt();n>0;n--){
                for(int i=0;i<rgb.length;i++)rgb[i]=0xff000000|in.readUnsignedByte()<<16|in.readUnsignedByte()<<8|in.readUnsignedByte();
                Engine.Scan scan=engine.run(rgb,false);
                for(int k=in.readInt();k>0;k--){
                    Set<Integer> ids=new TreeSet<>();
                    for(Meal.Item i:scan.portion(in.readFloat(),in.readFloat(),in.readFloat()).items)
                        ids.add(i.id==96?95:i.id);
                    System.out.println(ids);
                }
            }
        }
    }
}
