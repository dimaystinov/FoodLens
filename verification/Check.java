package studio.foodlens;
import java.awt.image.BufferedImage;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.imageio.ImageIO;
import java.io.*;
import java.util.*;

public class Check {
    public static void main(String[] args) throws Exception {
        Meal.Food[] db=Meal.load(new FileInputStream("assets/foods.tsv"));
        Meal rice=new Meal();
        Meal.Item item=new Meal.Item(66,.25,.6);
        rice.items.add(item);
        assert Math.abs(item.weight(db,24)-4*item.weight(db,12))<=2;
        item.manual=100;
        assert rice.totals(db,24)[0]==130 && rice.totals(db,30)[0]==130;
        assert Math.abs(rice.totals(db,24)[1]-2.69)<.01;
        int tp=0,fp=0,fn=0,n=0;
        try(Engine engine=new Engine(new FileInputStream("assets/meal.onnx"))){
            assert engine.run(new int[512*512]).portion(.5f,.5f,.45f).items.isEmpty();
            File root=new File("out/"+(args.length>0?args[0]:"test")+"/Images");
            for(File label:new File(root,"ann_dir/test").listFiles()){
                if(!label.getName().endsWith(".png"))continue;
                String name=label.getName().replace(".png",".jpg");
                BufferedImage img=ImageIO.read(new File(root,"img_dir/test/"+name));
                BufferedImage truth=ImageIO.read(label);
                BufferedImage square=new BufferedImage(512,512,BufferedImage.TYPE_INT_RGB);
                Graphics2D g=square.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                int w=img.getWidth(),h=img.getHeight(),size=Math.min(w,h),l=(w-size)/2,t=(h-size)/2;
                g.drawImage(img,0,0,512,512,l,t,l+size,t+size,null);g.dispose();
                Engine.Scan scan=engine.run(square.getRGB(0,0,512,512,null,0,512));
                Meal meal=scan.portion(.5f,.5f,.45f);
                int[] count=new int[256];int total=0;
                for(int y=0;y<size;y++)for(int x=0;x<size;x++){
                    if(Math.hypot(x+.5-size*.5,y+.5-size*.5)>size*.45)continue;
                    count[truth.getRaster().getSample(l+x,t+y,0)]++; total++;
                }
                Set<Integer> ids=new TreeSet<>();
                for(int i=1;i<=102;i++)if(count[i]>=total*.002)ids.add(i);
                System.out.print(name+" "+ids+" ->");
                double sum=0;
                for(Meal.Item a:meal.items){
                    sum+=a.fraction;
                    if(ids.remove(a.id))tp++;else fp++;
                    System.out.print(" "+a.id);
                }
                assert sum<=1.01;
                fn+=ids.size();n++;
                System.out.println();
            }
        }
        System.out.printf("%d photos, %d TP %d FP %d FN%n",n,tp,fp,fn);
    }
}
