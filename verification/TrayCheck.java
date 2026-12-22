package studio.foodlens;

import java.io.*;
import java.util.*;

/** Paired evaluation from a single frozen YOLO forward pass per image.
 * Inputs are anonymous RGB tensors. Ground truth stays in the Python evaluator. */
public final class TrayCheck {
    private static void write(DataOutputStream out,Engine.Scan s)throws IOException{
        for(int id:s.ids)out.writeByte(id==96?95:id);
    }
    public static void main(String[] args)throws Exception{
        try(Engine engine=new Engine(new FileInputStream("assets/meal.onnx"));
            DataInputStream in=new DataInputStream(new BufferedInputStream(System.in));
            DataOutputStream out=new DataOutputStream(new BufferedOutputStream(System.out))){
            engine.threshold=.35f;engine.iou=.55f;engine.multiScale=true;engine.limit=48;
            engine.trayHead=new TrayHead(new FileInputStream(args[0]));
            int[] rgb=new int[512*512];
            for(int n=in.readInt();n>0;n--){
                for(int i=0;i<rgb.length;i++)rgb[i]=0xff000000|in.readUnsignedByte()<<16|in.readUnsignedByte()<<8|in.readUnsignedByte();
                Engine.Scan scan=engine.run(rgb,false,false);
                write(out,scan);
                boolean routed=engine.trayHead.apply(scan,null);
                write(out,scan);
                out.writeBoolean(routed);out.flush();
            }
        }
    }
}
