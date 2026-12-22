package studio.foodlens;
import java.awt.image.*;
import java.awt.*;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
public class PlateCheck {
    public static void main(String[] args)throws Exception{
        Plate.Detector detector=new Plate.Detector();
        int[] rgb=new int[512*512];
        assert detector.detect(rgb)==null;
        int n=0;
        for(int x:new int[]{165,256,320})for(int y:new int[]{190,256})for(int r:new int[]{120,165,208})for(int sign:new int[]{1,-1}){
            Random rnd=new Random(31);
            for(int i=0;i<rgb.length;i++){
                double distance=Math.hypot(i%512-x,i/512-y);
                int color=130+(distance<r?sign:-sign)*65+rnd.nextInt(20);
                if(distance<r*.73)color=rnd.nextInt(230);
                rgb[i]=color*65793;
            }
            Plate p=detector.detect(rgb);
            if(p!=null&&Math.hypot(512*p.x-x,512*p.y-y)<8&&Math.abs(512*p.r-r)<8)n++;
        }
        System.out.println("within 8px "+n+"/36");assert n>=30;
        BufferedImage im=ImageIO.read(new File("out/test/Images/img_dir/test/00005949.jpg"));
        BufferedImage photo=new BufferedImage(512,512,BufferedImage.TYPE_INT_RGB);
        Graphics g=photo.getGraphics();g.setColor(Color.GRAY);g.fillRect(0,0,512,512);g.drawImage(im,0,64,512,384,null);g.dispose();
        Plate p=detector.detect(photo.getRGB(0,0,512,512,null,0,512));
        System.out.println(p==null?"not found":p.x+" "+p.y+" "+p.r+" "+p.quality);
    }
}
