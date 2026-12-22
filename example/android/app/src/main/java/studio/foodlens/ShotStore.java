package studio.foodlens;

import android.graphics.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

// Private drafts. Keep the exact masks, scores and features used on capture even after a model update.
final class ShotStore {
    private static final int VERSION=0x464c5303;
    private final File root;
    ShotStore(File root){this.root=root;}

    File[] entries(){
        File[] items=root.listFiles(f->f.isDirectory()&&!f.getName().startsWith("."));
        if(items==null)return new File[0];
        Arrays.sort(items,Comparator.reverseOrder());return items;
    }
    static File image(File dir){return new File(dir,"frame.png");}
    static File labels(File dir,int plate){return new File(dir,"corrected-"+plate+".txt");}
    static void update(File file,List<Polygons.Shape> shapes)throws IOException{
        StringBuilder rows=new StringBuilder();
        for(Polygons.Shape shape:shapes)rows.append(shape.row()).append('\n');
        File tmp=new File(file.getParentFile(),"."+file.getName());
        Files.write(tmp.toPath(),rows.toString().getBytes("UTF-8"));
        Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE);
    }
    File save(Engine.Scan s)throws IOException{
        String id=Cloud.id();
        File tmp=new File(root,"."+id),dest=new File(root,id);
        if(!tmp.mkdirs())throw new IOException("Папка снимков");
        try{
            Bitmap bitmap=Bitmap.createBitmap(s.pixels,Engine.N,Engine.N,Bitmap.Config.ARGB_8888);
            try(FileOutputStream file=new FileOutputStream(image(tmp))){
                if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,file))throw new IOException("PNG");
            }finally{bitmap.recycle();}
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(new FileOutputStream(new File(tmp,"scan.gz")))))){
                out.writeInt(VERSION);out.writeInt(s.scores.length-1);
                out.writeFloat(s.previewAspect);out.writeBoolean(s.tray);out.writeUTF(s.mode);out.writeBoolean(s.camera);out.writeBoolean(s.multiScale);out.writeBoolean(s.trained);
                out.writeFloat(s.cutoff);out.writeFloat(s.nms);out.writeInt(s.maxObjects);
                out.writeLong(s.ms);out.writeDouble(s.pre);out.writeDouble(s.infer);out.writeDouble(s.post);
                out.writeInt(s.plates.length);
                for(Plate p:s.plates){out.writeFloat(p.x);out.writeFloat(p.y);out.writeFloat(p.r);out.writeFloat(p.quality);}
                for(int[] a:new int[][]{s.ids,s.raw,s.instances})for(int v:a)out.writeInt(v);
                for(float[] a:new float[][]{s.scores,s.rawScores,s.features})for(float v:a)out.writeFloat(v);
                for(boolean v:s.personal)out.writeBoolean(v);
                for(int i=1;i<=s.maxObjects;i++)out.writeFloat(s.instanceScores.getOrDefault(i,0f));
            }
            if(!tmp.renameTo(dest))throw new IOException("Сохранение");
            return dest;
        }finally{if(tmp.exists())Dataset.remove(tmp);}
    }
    static Engine.Scan read(File dir,int maxLabels)throws IOException{
        Bitmap bitmap=BitmapFactory.decodeFile(image(dir).getPath());
        int[] pixels=new int[Engine.N*Engine.N];
        if(bitmap==null||bitmap.getWidth()!=Engine.N||bitmap.getHeight()!=Engine.N)throw new IOException("PNG");
        bitmap.getPixels(pixels,0,Engine.N,0,0,Engine.N,Engine.N);bitmap.recycle();
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(new File(dir,"scan.gz")))))){
            int version=in.readInt();
            if(version>VERSION||version<0x464c5301)throw new IOException("Версия снимка");
            int labels=in.readInt();
            if(labels<Meal.BUILTIN||labels>maxLabels)throw new IOException("Каталог продуктов");
            Engine.Scan s=new Engine.Scan(pixels,labels);
            if(version>=0x464c5303)s.previewAspect=in.readFloat();
            s.tray=version>=0x464c5302&&in.readBoolean();
            s.mode=in.readUTF();s.camera=in.readBoolean();s.multiScale=in.readBoolean();s.trained=in.readBoolean();
            s.cutoff=in.readFloat();s.nms=in.readFloat();s.maxObjects=in.readInt();
            s.ms=in.readLong();s.pre=in.readDouble();s.infer=in.readDouble();s.post=in.readDouble();
            int count=in.readInt();
            if(count<0||count>100)throw new IOException("Тарелки");
            s.plates=new Plate[count];
            for(int i=0;i<count;i++)s.plates[i]=new Plate(in.readFloat(),in.readFloat(),in.readFloat(),in.readFloat());
            if(count>0)s.plate=s.plates[0];
            for(int[] a:new int[][]{s.ids,s.raw,s.instances})for(int i=0;i<a.length;i++)a[i]=in.readInt();
            for(float[] a:new float[][]{s.scores,s.rawScores,s.features})for(int i=0;i<a.length;i++)a[i]=in.readFloat();
            for(int i=0;i<s.personal.length;i++)s.personal[i]=in.readBoolean();
            if(version>=0x464c5303)for(int i=1;i<=s.maxObjects;i++){
                float value=in.readFloat();if(value>0)s.instanceScores.put(i,value);
            }
            if(in.read()!=-1)throw new IOException("Формат снимка");
            return s;
        }
    }
}
