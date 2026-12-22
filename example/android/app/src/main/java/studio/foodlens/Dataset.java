package studio.foodlens;
import android.graphics.Bitmap;
import org.json.*;
import android.graphics.BitmapFactory;
import java.nio.charset.StandardCharsets;
import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.util.zip.*;

final class Dataset {
    final File root,model;
    private final File products;
    private final List<Meal.Food> custom=new ArrayList<>();
    Dataset(File files){
        root=new File(files,"plates");root.mkdirs();model=new File(files,"personal.bin");
        products=new File(files,"products.tsv");
        if(products.isFile())try{
            for(String row:Files.readAllLines(products.toPath(),StandardCharsets.UTF_8))
                custom.add(Meal.Food.parse(row));
        }catch(IOException e){throw new IllegalStateException(e);}
    }
    synchronized int add(Meal.Food food)throws IOException{
        for(int i=0;i<custom.size();i++)if(custom.get(i).key.equals(food.key))return Meal.BUILTIN+i+1;
        List<String> rows=new ArrayList<>();
        for(Meal.Food entry:custom)rows.add(entry.row());
        rows.add(food.row());
        File tmp=new File(products.getPath()+".part");
        Files.write(tmp.toPath(),rows,StandardCharsets.UTF_8);
        Files.move(tmp.toPath(),products.toPath(),StandardCopyOption.ATOMIC_MOVE);
        custom.add(food);
        return Meal.BUILTIN+custom.size();
    }
    synchronized Meal.Food[] catalog(Meal.Food[] base){
        int count=Meal.BUILTIN+1+custom.size();
        if(count==base.length)return base;
        Meal.Food[] result=Arrays.copyOf(base,count);
        for(int i=0;i<custom.size();i++)result[Meal.BUILTIN+1+i]=custom.get(i);
        return result;
    }
    synchronized int labels(){return Meal.BUILTIN+custom.size();}
    synchronized JSONObject definitions(String segments)throws JSONException{
        JSONObject defs=new JSONObject();
        for(Polygons.Shape shape:Polygons.parse(segments))if(shape.id>Meal.BUILTIN)
            defs.put(String.valueOf(shape.id),custom.get(shape.id-Meal.BUILTIN-1).row());
        return defs;
    }
    // Local IDs follow creation order. Another device can have the same IDs in a different order.
    String restoreProducts(String defs,String segments)throws Exception{
        JSONObject products=defs.isEmpty()?new JSONObject():new JSONObject(defs);
        Map<Integer,Integer> ids=new HashMap<>();
        for(Iterator<String> it=products.keys();it.hasNext();){
            String key=it.next();
            ids.put(Integer.parseInt(key),add(Meal.Food.parse(products.getString(key))));
        }
        if(segments.isEmpty())return segments;
        List<String> rows=new ArrayList<>();
        for(Polygons.Shape shape:Polygons.parse(segments)){
            if(shape.id>Meal.BUILTIN){
                Integer local=ids.get(shape.id);
                if(local==null)throw new IOException("Missing custom product");
                shape.id=local;
            }
            rows.add(shape.row());
        }
        return String.join("\n",rows);
    }
    File[] entries(){
        File[] items=root.listFiles(f->f.isDirectory()&&!f.getName().startsWith("."));
        if(items==null)return new File[0];Arrays.sort(items);return items;
    }
    static void remove(File dir)throws IOException{
        File[] files=dir.listFiles();if(files!=null)for(File f:files)Files.deleteIfExists(f.toPath());
        Files.deleteIfExists(dir.toPath());
    }
    synchronized void save(Engine.Scan scan,List<Polygons.Shape> shapes,String summary,String id)throws IOException{
        if(shapes.isEmpty())throw new IOException("Добавьте контур");
        if(new File(root,id).isDirectory())return;
        File tmp=new File(root,"."+id);
        if(!tmp.mkdir())throw new IOException("Папка");
        try{
            Bitmap bitmap=Bitmap.createBitmap(scan.pixels,Engine.N,Engine.N,Bitmap.Config.ARGB_8888);
            try(FileOutputStream file=new FileOutputStream(new File(tmp,"frame.png"))){
                if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,file))throw new IOException("PNG");
            }
            StringBuilder rows=new StringBuilder();
            try(DataOutputStream d=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(new File(tmp,"features"))))){
                d.writeInt(shapes.size());
                for(Polygons.Shape shape:shapes){
                    float[] x=Personal.pool(scan.features,shape.raster(),1);
                    if(x==null)throw new IOException("Проверьте контур");
                    d.writeInt(shape.id);
                    for(float v:x)d.writeFloat(v);
                    rows.append(shape.row()).append('\n');
                }
            }
            Files.write(new File(tmp,"labels.txt").toPath(),rows.toString().getBytes("UTF-8"));
            Files.write(new File(tmp,"meal.txt").toPath(),summary.getBytes("UTF-8"));
            if(!tmp.renameTo(new File(root,id)))throw new IOException("Сохранение");
        }finally{if(tmp.exists())remove(tmp);}
    }
    // Link exports created before cloud and dataset IDs were unified without replacing the original PNG.
    synchronized boolean hasSample(String id,String labels,String summary)throws IOException{
        if(new File(root,id).isDirectory())return true;
        for(File dir:entries()){
            if(dir.getName().length()>22)continue;
            File marker=new File(dir,"cloud-id");
            if(marker.isFile()){
                if(id.equals(read(marker)))return true;
            }else if(summary.equals(read(new File(dir,"meal.txt")))&&labels.trim().equals(read(new File(dir,"labels.txt")).trim())){
                Files.write(marker.toPath(),id.getBytes(StandardCharsets.UTF_8));return true;
            }
        }
        return false;
    }
    static String read(File f)throws IOException{
        return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);
    }
    void importSample(String id,String labels,String summary,byte[] jpeg,long time,Engine engine)throws Exception{
        List<Polygons.Shape> shapes=Polygons.parse(labels);
        for(Polygons.Shape shape:shapes)if(shape.id<1||shape.id>labels()||shape.size()<3)throw new IOException("Labels");
        Bitmap bitmap=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
        if(bitmap==null||bitmap.getWidth()!=512||bitmap.getHeight()!=512)throw new IOException("JPEG");
        int[] pixels=new int[512*512];
        bitmap.getPixels(pixels,0,512,0,0,512,512);bitmap.recycle();
        save(engine.run(pixels,false),shapes,summary,id);
        new File(root,id).setLastModified(time);
    }
    synchronized Personal train()throws IOException{
        Personal head=new Personal(labels());
        for(File f:entries())try(DataInputStream d=new DataInputStream(new BufferedInputStream(new FileInputStream(new File(f,"features"))))){
            int n=d.readInt();
            for(int i=0;i<n;i++){
                int id=d.readInt();float[] x=new float[Personal.D];
                for(int j=0;j<x.length;j++)x[j]=d.readFloat();head.add(x,id);
            }
        }
        head.fit();head.write(model);return head;
    }
    synchronized void export(OutputStream dest,Meal.Food[] db)throws IOException{
        File[] files=entries();
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(dest))){
            if(files.length==0)throw new IOException("Нет данных");
            StringBuilder yaml=new StringBuilder("train: images/train\nval: images/").append(files.length==1?"train":"val").append("\nnames:\n");
            for(int j=1;j<db.length;j++)yaml.append("  ").append(j-1).append(": '").append(db[j].name.replace("'","''")).append("'\n");
            zip.putNextEntry(new ZipEntry("data.yaml"));zip.write(yaml.toString().getBytes("UTF-8"));zip.closeEntry();
            for(int j=0;j<files.length;j++){
                File f=files[j];String key=(files.length>1&&j%5==0?"val/":"train/")+f.getName();
                zip.putNextEntry(new ZipEntry("images/"+key+".png"));Files.copy(new File(f,"frame.png").toPath(),zip);zip.closeEntry();
                zip.putNextEntry(new ZipEntry("labels/"+key+".txt"));Files.copy(new File(f,"labels.txt").toPath(),zip);zip.closeEntry();
            }
        }
    }
}
