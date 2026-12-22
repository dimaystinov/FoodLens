package studio.foodlens;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.util.zip.*;

public class ModelCheck {
    public static void main(String[] args)throws Exception{
        File privateHead=File.createTempFile("personal",".bin");
        try(Engine engine=new Engine(new FileInputStream("assets/meal.onnx"));ZipFile file=new ZipFile(args[0])){
            String name=file.stream().map(ZipEntry::getName).filter(s->s.endsWith(".png")).findFirst().get();
            BufferedImage img=ImageIO.read(file.getInputStream(file.getEntry(name)));
            int[] rgb=img.getRGB(0,0,512,512,null,0,512);
            Engine.Scan scan=engine.run(rgb);
            assert scan.plate!=null;
            Meal original=scan.portion(scan.plate.x,scan.plate.y,scan.plate.r);
            List<Polygons.Shape> all=Polygons.trace(scan,original,scan.plate.x,scan.plate.y,scan.plate.r);
            assert all.size()>=2;
            String label=name.replace("images/","labels/").replace(".png",".txt");
            List<Polygons.Shape> saved=Polygons.parse(new String(file.getInputStream(file.getEntry(label)).readAllBytes()));
            int count=Math.max(Meal.BUILTIN,saved.stream().mapToInt(s->s.id).max().orElse(0));
            Personal model=new Personal(count);
            for(Polygons.Shape shape:saved){
                assert shape.size()>=3&&shape.id>0&&shape.id<=count;
                assert shape.area()==Polygons.parse(shape.row()).get(0).area();
                model.add(Personal.pool(scan.features,shape.raster(),1),shape.id);
            }
            model.fit();model.write(privateHead);engine.head=Personal.read(privateHead,count);
            for(Personal.Sample sample:model.samples)assert engine.head.predict(sample.x,0)==sample.y+1;
            Engine.Scan adapted=engine.run(rgb);
            System.out.printf("Round-trip %d instances, plate %.3f %.3f %.3f, original and learned IDs%n",saved.size(),scan.plate.x,scan.plate.y,scan.plate.r);
            for(Meal.Item i:original.items)System.out.print(i.id+" ");System.out.println();
            Set<Integer> received=new HashSet<>();
            for(Meal.Item i:adapted.portion(scan.plate.x,scan.plate.y,scan.plate.r).items){System.out.print(i.id+" ");received.add(i.id);}
            System.out.println();
            for(Polygons.Shape s:saved)assert received.contains(s.id);
            engine.personalized=false;
            assert Arrays.equals(scan.ids,engine.run(rgb).ids);
            assert new Plate.Detector().detect(new int[236*236])==null;
        }finally{privateHead.delete();}
    }
}
