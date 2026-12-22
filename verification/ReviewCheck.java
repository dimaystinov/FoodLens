package studio.foodlens;
import java.util.*;

final class ReviewCheck {
    public static void main(String[] args){
        Polygons.Shape square=new Polygons.Shape(14);
        square.add(60,60);square.add(62,60);square.add(62,62);square.add(60,62);
        int[] raw=new int[128*128];
        raw[0]=1; // outside plate
        raw[60*128+60]=14;raw[60*128+61]=14;
        raw[61*128+60]=31;raw[62*128+62]=31;
        Review d=new Review(raw,List.of(square),.5f,.5f,.45f);
        assert d.missing==1&&d.wrong==1&&d.extra==1&&d.correct==2;
        assert Math.abs(d.iou()-1./3)<1e-8;
        assert d.difference[0]==0&&d.difference[61*128+61]==1;
        System.out.println("Review mask OK");
    }
}
