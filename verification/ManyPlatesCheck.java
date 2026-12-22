package studio.foodlens;
import java.util.*;

public final class ManyPlatesCheck {
    static int[] table(int[][] plates,int dx){
        int[] rgb=new int[512*512];
        Random rand=new Random(31);
        for(int i=0;i<rgb.length;i++){
            int c=55+rand.nextInt(20);
            for(int[] p:plates){
                double d=Math.hypot(i%512-p[0]-dx,i/512-p[1]);
                if(d<p[2])c=208+rand.nextInt(25);
                if(d<p[2]*.75)c=65+rand.nextInt(150);
            }
            rgb[i]=c*65793;
        }
        return rgb;
    }
    public static void main(String[] args){
        for(int[][] layout:new int[][][]{
            {{254,106,82},{253,326,91}},
            {{130,250,109},{383,250,111}},
            {{250,119,97},{260,390,107}},
            {{104,115,90},{365,135,105},{275,375,101}},
            {{123,120,99},{389,132,88},{115,382,90},{372,380,80}}
        }){
            Plate.Detector detector=new Plate.Detector();
            for(int dx=0;dx<6;dx++){
                Plate[] found=detector.all(table(layout,dx),dx!=0);
                assert found.length==layout.length:layout.length+" plates, found "+found.length;
                for(int i=0;i<found.length;i++){
                    Plate p=found[i];
                    assert Math.hypot(512*p.x-layout[i][0]-dx,512*p.y-layout[i][1])<8;
                    assert Math.abs(512*p.r-layout[i][2])<8;
                }
            }
        }
        int[][] small={{200,145,44},{313,145,43},{200,333,45},{313,333,44}};
        Plate[] portrait=new Plate.Detector().all(table(small,0),false,1440f/3120);
        assert portrait.length==4:"Portrait table: "+portrait.length;
        Engine.Scan s=new Engine.Scan(new int[512*512]);
        for(int k=0;k<s.ids.length;k++)s.ids[k]=k%128<64?1:2;
        for(int side=0;side<2;side++){
            Meal m=s.portion(.25f+side*.5f,.5f,.2f);
            assert m.items.size()==1&&m.items.get(0).id==side+1;
        }
        // Identical food on two plates plus a third item outside both rims.
        Arrays.fill(s.ids,0);
        s.maxObjects=4;
        s.setRims(new Plate[]{new Plate(.5f,.2f,.15f,1),new Plate(.5f,.75f,.15f,1)});
        for(int i=0;i<4;i++)for(int x=0;x<8;x++)for(int y=0;y<8;y++){
            int k=(new int[]{21,92,55,40}[i]+y)*128+(i==3?0:60)+x;
            s.instances[k]=i+1;s.ids[k]=i<2?61:64;
        }
        s.portrait(1440f/3120);
        List<Engine.Scan.ObjectMask> objects=s.objects();
        assert objects.size()==3;
        assert objects.stream().filter(m->m.id==61).count()==2;
        for(int plate=-1;plate<2;plate++){
            int target=plate;
            assert objects.stream().filter(m->m.plate(s.plates)==target).count()==1;
        }
        for(Plate plate:s.plates){
            Meal portion=s.portion(plate.x,plate.y,plate.r);
            assert portion.items.size()==1&&portion.items.get(0).id==61;
        }
        System.out.println("Two, three and four plates, tracking and separate portions OK");
    }
}
