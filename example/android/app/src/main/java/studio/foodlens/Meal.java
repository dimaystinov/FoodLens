package studio.foodlens;
import java.io.*;
import java.util.*;

final class Meal {
    static final int BUILTIN=102;
    static final class Food {
        final int serving;
        final String key;
        final String name;
        final double gramsPerCm2;
        final double[] macro=new double[4];
        Food(String line){
            String[] s=line.split("\t");
            serving=0;key=null;
            name=s[1]; gramsPerCm2=Double.parseDouble(s[2]);
            for(int j=0;j<4;j++)macro[j]=Double.parseDouble(s[j+3]);
        }
        // A user-defined serving has no measured surface density.
        Food(String key,String name,int grams,double[] values){
            if(name.isEmpty()||name.length()>64||name.matches("(?s).*\\p{Cntrl}.*")
                ||grams<1||grams>10000||values.length!=4)throw new IllegalArgumentException("Invalid product");
            this.key=UUID.fromString(key).toString();this.name=name;this.serving=grams;gramsPerCm2=0;
            double sum=0;
            for(int j=0;j<4;j++){
                double v=values[j];
                if(!Double.isNaN(v)){
                    if(v<0||v>(j==0?1000:100))throw new IllegalArgumentException("Invalid nutrition");
                    if(j>0)sum+=v;
                }
                macro[j]=v;
            }
            if(sum>100.01)throw new IllegalArgumentException("Invalid macros");
        }
        String row(){
            StringBuilder b=new StringBuilder(key).append('\t').append(name).append('\t').append(serving);
            for(double value:macro)b.append('\t').append(value);
            return b.toString();
        }
        static Food parse(String row){
            String[] parts=row.split("\t");
            if(parts.length!=7)throw new IllegalArgumentException("Product");
            double[] values=new double[4];
            for(int i=0;i<4;i++)values[i]=Double.parseDouble(parts[i+3]);
            return new Food(parts[0],parts[1],Integer.parseInt(parts[2]),values);
        }
    }
    static Food[] load(InputStream in) throws IOException {
        Food[] list=new Food[BUILTIN+1];
        try(BufferedReader r=new BufferedReader(new InputStreamReader(in,"UTF-8"))){
            for(int i=1;i<list.length;i++){
                String row=r.readLine();
                if(!row.startsWith(i+"\t"))throw new IOException("Food ID "+i);
                list[i]=new Food(row);
            }
        }
        return list;
    }
    static final class Item {
        final int source;
        int id;
        double fraction,score;
        int manual;
        Item(int id,double fraction,double score){
            this.id=id;source=id;this.fraction=fraction;this.score=score;
        }
        int weight(Food[] db,double cm){
            if(manual>0)return manual;
            if(db[id].serving>0)return db[id].serving;
            return Math.max(1,(int)Math.round(fraction*Math.PI*cm*cm/4*db[id].gramsPerCm2));
        }
    }
    final ArrayList<Item> items=new ArrayList<>();
    double[] totals(Food[] db,double cm){
        double[] a=new double[5];
        for(Item t:items){
            int grams=t.weight(db,cm);
            for(int j=0;j<4;j++)a[j]+=db[t.id].macro[j]*grams/100;
            a[4]+=grams;
        }
        return a;
    }
}
