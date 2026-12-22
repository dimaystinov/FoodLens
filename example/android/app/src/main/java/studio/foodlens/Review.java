package studio.foodlens;

import java.util.List;

/** Compare the base segmentation to the user's polygons on the same plate and raster. */
final class Review {
    final byte[] difference=new byte[Engine.S*Engine.S];
    int missing,extra,wrong,correct;
    Review(int[] raw,List<Polygons.Shape> shapes,float cx,float cy,float radius){
        int[] truth=new int[raw.length];
        for(Polygons.Shape shape:shapes){
            int[] mask=shape.raster();
            for(int i=0;i<mask.length;i++)if(mask[i]!=0)truth[i]=shape.id;
        }
        int side=Engine.S;
        for(int i=0;i<raw.length;i++){
            double x=(i%side+.5)/side-cx,y=(i/side+.5)/side-cy;
            if(x*x+y*y>radius*radius)continue;
            if(raw[i]==truth[i]){if(raw[i]!=0)correct++;}
            else if(raw[i]==0){missing++;difference[i]=1;}
            else if(truth[i]==0){extra++;difference[i]=2;}
            else{wrong++;difference[i]=3;}
        }
    }
    double iou(){return (double)correct/Math.max(1,correct+missing+extra+2*wrong);}
}
