package studio.foodlens;
import java.util.*;

final class Polygons {
    static final int S=128;
    static final class Shape {
        int id;
        final ArrayList<Integer> points=new ArrayList<>();
        Shape(int id){this.id=id;}
        void add(int x,int y){int p=x+y*(S+1);if(points.isEmpty()||points.get(points.size()-1)!=p)points.add(p);}
        int x(int i){return points.get(i)%(S+1);}
        int y(int i){return points.get(i)/(S+1);}
        int size(){return points.size();}
        boolean contains(float x,float y){
            boolean on=false;
            for(int i=0,j=size()-1;i<size();j=i++)
                if((y(i)>y)!=(y(j)>y)&&x<(x(j)-x(i))*(y-y(i))/(y(j)-y(i))+x(i))on=!on;
            return on;
        }
        int[] raster(){
            int[] mask=new int[S*S];
            for(int y=0;y<S;y++)for(int x=0;x<S;x++)if(contains(x+.5f,y+.5f))mask[y*S+x]=1;
            return mask;
        }
        double area(){
            int a=0;
            for(int i=0,j=size()-1;i<size();j=i++)a+=x(j)*y(i)-x(i)*y(j);
            return .5*a;
        }
        String row(){
            StringBuilder b=new StringBuilder().append(id-1);
            for(int i=0;i<size();i++)b.append(' ').append((float)x(i)/S).append(' ').append((float)y(i)/S);
            return b.toString();
        }
    }
    static List<Shape> parse(String txt){
        List<Shape> list=new ArrayList<>();
        for(String row:txt.split("\n")){
            if(row.trim().isEmpty())continue;
            String[] bits=row.trim().split("\\s+");
            Shape shape=new Shape(Integer.parseInt(bits[0])+1);
            for(int i=1;i<bits.length;i+=2)shape.add(Math.round(S*Float.parseFloat(bits[i])),Math.round(S*Float.parseFloat(bits[i+1])));
            list.add(shape);
        }
        return list;
    }
    // Trace oriented pixel edges, keeping outer contours and splitting disconnected components.
    static List<Shape> trace(Engine.Scan scan,Meal meal,float cx,float cy,float radius){
        int[] label=new int[scan.scores.length],map=new int[S*S];
        for(Meal.Item t:meal.items)if(t.source!=0)label[t.source]=t.id;
        // Instance and class are independent. Custom IDs may exceed the mask width.
        int[] selected=scan.forPlate(scan.ids,cx,cy,radius);
        TreeMap<Integer,Integer> instances=new TreeMap<>();
        for(int i=0;i<map.length;i++){
            int id=label[selected[i]];
            if(id==0||Math.hypot(i%S+.5-S*cx,i/S+.5-S*cy)>S*radius)continue;
            int v=scan.instances[i];map[i]=v;instances.put(v,id);
        }
        List<Shape> list=new ArrayList<>();
        int w=S+1;int[] d={1,w,-1,-w},edge=new int[w*w];
        for(int instance:instances.keySet()){
            Arrays.fill(edge,0);
            for(int i=0;i<map.length;i++)if(map[i]==instance){
                int x=i%S,y=i/S,p=y*w+x;
                if(y==0||map[i-S]!=instance)edge[p]|=1;
                if(x==S-1||map[i+1]!=instance)edge[p+1]|=2;
                if(y==S-1||map[i+S]!=instance)edge[p+w+1]|=4;
                if(x==0||map[i-1]!=instance)edge[p+w]|=8;
            }
            for(int start=0;start<edge.length;start++)while(edge[start]!=0){
                Shape shape=new Shape(instances.get(instance));
                int p=start,dir=Integer.numberOfTrailingZeros(edge[p]);
                do{
                    int next=(dir+1)%4;
                    while((edge[p]&(1<<next))==0)next=(next+3)%4;
                    if(next!=dir||p==start)shape.points.add(p);
                    edge[p]&=~(1<<next);dir=next;p+=d[dir];
                }while(p!=start);
                if(shape.size()>=3&&shape.area()>=5)list.add(shape);
            }
        }
        return list;
    }
}
