package studio.foodlens;


final class PlateMatch {
    // At most four detected circles. Maximize the number of matches, then summed IoU.
    static int[] assign(Plate[] reference,Plate[] found){
        int[] best=new int[reference.length];
        search(reference,found,0,0,new int[reference.length],0,best,-1);
        return best;
    }
    private static double search(Plate[] ref,Plate[] found,int i,int used,int[] current,double score,int[] best,double max){
        if(i==ref.length){
            if(score>max)System.arraycopy(current,0,best,0,current.length);
            return Math.max(max,score);
        }
        current[i]=-1;
        max=search(ref,found,i+1,used,current,score,best,max);
        for(int j=0;j<found.length;j++)if((used&(1<<j))==0){
            double iou=overlap(ref[i],found[j]);
            if(iou<.5)continue;
            current[i]=j;
            max=search(ref,found,i+1,used|(1<<j),current,score+5+iou,best,max);
        }
        return max;
    }
    static double overlap(Plate a,Plate b){
        double r=a.r,s=b.r,d=Math.hypot(a.x-b.x,a.y-b.y);
        if(d>=r+s)return 0;
        if(d<=Math.abs(r-s))return Math.min(r*r,s*s)/Math.max(r*r,s*s);
        double x=(d*d+r*r-s*s)/(2*d);
        double area=r*r*Math.acos(x/r)+s*s*Math.acos((d-x)/s)-d*Math.sqrt(Math.max(0,r*r-x*x));
        return area/(Math.PI*(r*r+s*s)-area);
    }
}
