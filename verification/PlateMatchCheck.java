package studio.foodlens;

import java.util.Arrays;

public final class PlateMatchCheck {
    private static Plate circle(float x,float r){return new Plate(x,.5f,r,1);}
    public static void main(String[] args){
        Plate a=circle(.3f,.2f),b=circle(.43f,.2f),nearBoth=circle(.35f,.2f),onlyA=circle(.22f,.2f);
        assert PlateMatch.overlap(a,a)==1;
        assert PlateMatch.overlap(a,circle(.9f,.2f))==0;
        assert Math.abs(PlateMatch.overlap(a,circle(.3f,.1f))-.25)<1e-6;
        Plate[] truth={a,b};
        assert Arrays.equals(PlateMatch.assign(truth,new Plate[0]),new int[]{-1,-1});
        assert Arrays.equals(PlateMatch.assign(truth,new Plate[]{nearBoth}),new int[]{0,-1});
        assert Arrays.equals(PlateMatch.assign(truth,new Plate[]{nearBoth,onlyA}),new int[]{1,0});
        assert Arrays.equals(PlateMatch.assign(truth,new Plate[]{b,a,a}),new int[]{1,0});
        System.out.println("One-to-one circle matching, IoU, ambiguous and missing plates OK");
    }
}
