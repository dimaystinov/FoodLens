package studio.foodlens;
import java.util.Arrays;

public final class CameraInputCheck {
    public static void main(String[] args) {
        final int w=1280,h=720;
        byte[] frame=new byte[w*h*3/2];
        Arrays.fill(frame,w*h,frame.length,(byte)128);
        for(int i=0;i<w*h;i++){
            int x=i%w,y=i/w;
            // Deliberately different luminance for each quadrant, with a bright outer margin.
            frame[i]=(byte)(x<345||x>=935||y<65||y>=655?235:
                32+(x>=w/2?48:0)+(y>=h/2?96:0));
        }
        int[][] order={{0,1,2,3},{2,0,3,1},{3,2,1,0},{1,3,0,2}};
        for(int rotation=0;rotation<360;rotation+=90){
            int[] rgb=CameraInput.rgb(frame,w,h,rotation,1440f/3120);
            for(int y=0;y<512;y++)for(int x=0;x<512;x++){
                int index=order[rotation/90][(x>=256?1:0)+(y>=256?2:0)];
                int luma=((16+48*index)*298+128)>>8;
                assert rgb[y*512+x]==(0xff000000|luma*65793):"padding, crop, or rotation "+rotation+" "+x+" "+y;
            }
        }
        int[] full=CameraInput.full(frame,w,h,90,1440f/3120);
        assert full[256*512+1]==0xff727272;
        assert (full[256]&255)==255&&(full[511*512+256]&255)==255;
        assert (full[256*512+256]&255)!=255;
        // A 4:3 surface shows the full width of the rotated 16:9 image.
        int[] rgb=CameraInput.rgb(frame,w,h,90,.75f);
        assert (rgb[0]&255)==255 && (rgb[256*512+256]&255)!=255;
        System.out.println("Camera crop, rotation and full-width mapping OK");
    }
}
