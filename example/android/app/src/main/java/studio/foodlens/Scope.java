package studio.foodlens;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;

final class Scope extends View {
    private final Paint p=new Paint(3);
    private final float dp=getResources().getDisplayMetrics().density;
    static final int[] colors={0xff5ad5fa,0xffffbd5e,0xff55e89b,0xffff8597,0xffcd9dff,0xffffdf54};
    private final Bitmap mask=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888);
    private Bitmap still;
    private boolean camera=true;
    boolean demo;
    List<Engine.Scan.ObjectMask> scene;
    int active;
    Plate[] plates={};
    java.util.function.IntConsumer select;
    boolean masks=true,names=true,confidence=true,found;
    int opacity=60;
    float cx=.5f,cy=.5f,r=.45f;
    Runnable moved;
    private boolean resizing,selecting;
    private float dx,dy;
    private Engine.Scan scan;
    private int[] selectedMask;
    private Meal meal;
    Meal.Food[] db;
    double diameter;
    Scope(Context c){super(c);}
    void reset(){plates=new Plate[0];active=0;cx=cy=.5f;r=.45f;still=null;camera=true;found=false;scan=null;selectedMask=null;invalidate();}
    void freeze(Engine.Scan scan){
        camera=scan.camera;still=Bitmap.createBitmap(scan.pixels,Engine.N,Engine.N,Bitmap.Config.ARGB_8888);
        invalidate();
    }
    int color(int i){return colors[i%colors.length];}
    void update(Engine.Scan s,Meal m){
        scan=s;meal=m;
        selectedMask=s==null?null:scene==null?s.forPlate(s.ids,cx,cy,r):s.instances;
        if(s!=null){
            int n=128;
            int[] map=new int[Math.max(s.scores.length,s.maxObjects+1)],pixels=new int[n*n];
            if(scene!=null){
                for(int i=0;i<scene.size();i++)map[scene.get(i).instance]=color(i);
            }else for(int i=0;i<meal.items.size();i++){
                int source=meal.items.get(i).source;
                if(source!=0)map[source]=color(i);
            }
            for(int i=0;i<pixels.length;i++){
                int id=selectedMask[i];
                if(map[id]==0)continue;
                boolean edge=i<n||i>=n*(n-1)||i%n==0||i%n==n-1||selectedMask[i-1]!=id||
                    selectedMask[i+1]!=id||selectedMask[i-n]!=id||selectedMask[i+n]!=id;
                pixels[i]=edge?map[id]:(map[id]&0xffffff)|(opacity<<24);
            }
            mask.setPixels(pixels,0,n,0,0,n,n);
        }
        invalidate();
    }
    float size(){
        if(scan!=null&&scan.previewAspect>0)return Math.min(getHeight(),getWidth()/scan.previewAspect);
        return Math.min(getWidth(),getHeight());
    }
    float left(){return (getWidth()-size())/2f;}
    float top(){return (getHeight()-size())*(camera?.5f:.42f);}
    private void badges(Canvas c,float l,float t,float w){
        if(plates.length<2)return;
        p.setTextAlign(Paint.Align.CENTER);p.setTextSize(14*dp);
        for(int i=0;i<plates.length;i++){
            boolean current=i==active;
            float x=l+(current?cx:plates[i].x)*w;
            float y=t+(current?cy:plates[i].y)*w;
            float radius=(current?r:plates[i].r)*w;
            if(!current){
                p.setStyle(Paint.Style.STROKE);p.setColor(0xeaffffff);p.setStrokeWidth(1.7f*dp);
                p.setPathEffect(new DashPathEffect(new float[]{6*dp,4*dp},0));
                c.drawCircle(x,y,radius,p);p.setPathEffect(null);
            }
            p.setStyle(Paint.Style.FILL);
            float top=Math.max(t+14*dp,y-radius+14*dp);
            p.setColor(current?0xff61f3bb:0xe51b1b1e);
            c.drawCircle(x,top,13*dp,p);
            p.setColor(current?0xff102f28:Color.WHITE);
            c.drawText(String.valueOf(i+1),x,top+5*dp,p);
        }
        p.setTextAlign(Paint.Align.LEFT);
    }
    @Override protected void onDraw(Canvas c){drawOverlay(c,false);}
    void drawOverlay(Canvas c,boolean annotated){
        float w=size(),l=left(),t=top(); RectF rect=new RectF(l,t,l+w,t+w);
        p.reset();p.setAntiAlias(true);p.setFilterBitmap(true);
        if(still!=null){c.drawColor(0xff0a0a0e);c.drawBitmap(still,null,rect,p);}
        if(scan==null&&still==null)return;
        Path path=new Path();path.addCircle(l+cx*w,t+cy*w,r*w,Path.Direction.CW);
        if(scene!=null){
            if(masks||annotated)c.drawBitmap(mask,null,rect,p);
        }else{
            c.save();c.clipOutPath(path);c.drawColor(0x35000000);c.restore();
            if(scan!=null&&masks){c.save();c.clipPath(path);c.drawBitmap(mask,null,rect,p);c.restore();}
        }
        if(scene==null||found||still!=null){
            p.setStyle(Paint.Style.STROKE);p.setColor(0x55000000);p.setStrokeWidth(3*dp);c.drawPath(path,p);
            p.setColor(found?0xff61f3bb:0xeaffffff);p.setStrokeWidth(1.6f*dp);
            if(!found)p.setPathEffect(new DashPathEffect(new float[]{7*dp,5*dp},0));
            c.drawPath(path,p);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);
            if(!demo&&still!=null)c.drawCircle(l+(cx+r*.707f)*w,t+(cy+r*.707f)*w,6*dp,p);
        }
        badges(c,l,t,w);
        if(scan==null||(!names&&!annotated))return;
        p.setTextSize((demo?12:14)*dp);p.setTypeface(Typeface.create("sans-serif-medium",0));
        List<RectF> drawn=new ArrayList<>();
        for(int j=0;j<(scene==null?meal.items.size():scene.size());j++){
            float centerX,centerY;
            String name;
            if(scene!=null){
                Engine.Scan.ObjectMask object=scene.get(j);
                centerX=object.cx();centerY=object.cy();name=db[object.id].name;
                if(confidence)name+=scan.personal[object.id]?"  • моё":"  "+Math.round(object.confidence*100)+"%";
            }else{
                Meal.Item a=meal.items.get(j);if(a.source==0)continue;
                int sx=0,sy=0,n=0;
                for(int i=0;i<selectedMask.length;i++)if(selectedMask[i]==a.source&&
                    Math.hypot(i%128+.5-128*cx,i/128+.5-128*cy)<=r*128){
                    sx+=i%128;sy+=i/128;n++;
                }
                if(n==0)continue;
                centerX=(sx/(float)n+.5f)/128;centerY=(sy/(float)n+.5f)/128;
                name=db[a.id].name;
                if(demo&&confidence&&a.id==a.source)name+=scan.personal[a.id]?"  • моё":"  "+Math.round(a.score*100)+"%";
            }
            name=android.text.TextUtils.ellipsize(name,new android.text.TextPaint(p),
                Math.max(1,getWidth()-40*dp),android.text.TextUtils.TruncateAt.END).toString();
            float width=p.measureText(name)+24*dp;
            float x=Math.max(6*dp,Math.min(getWidth()-width-6*dp,l+centerX*w-width/2));
            float y=Math.max(14*dp,Math.min(getHeight()-14*dp,t+centerY*w));
            RectF box=new RectF(x,y-12*dp,x+width,y+12*dp);
            for(int k=0;k<=drawn.size();k++){boolean overlap=false;for(RectF b:drawn)if(RectF.intersects(b,box))overlap=true;
                if(!overlap)break;box.offset(0,box.bottom+26*dp>getHeight()?-26*dp:26*dp);}
            drawn.add(box);p.setColor(0xd61a1a1e);c.drawRoundRect(box,12*dp,12*dp,p);
            p.setColor(color(j));c.drawCircle(x+9*dp,box.centerY(),3*dp,p);
            p.setColor(Color.WHITE);c.drawText(name,x+16*dp,box.centerY()+4*dp,p);
        }
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(demo)return false;
        float x=(e.getX()-left())/size(),y=(e.getY()-top())/size();
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&plates.length>1&&select!=null){
            for(int i=0;i<plates.length;i++)if(i!=active&&Math.hypot(x-plates[i].x,y-plates[i].y)<=plates[i].r){
                selecting=true;select.accept(i);return true;
            }
        }
        if(selecting){
            if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)selecting=false;
            return true;
        }
        if(still==null)return false;
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                dx=x-cx;dy=y-cy;resizing=Math.abs(Math.hypot(dx,dy)-r)<Math.max(.02,18*dp/size());return true;
            case MotionEvent.ACTION_MOVE:
                if(resizing)r=Math.min(.85f,Math.max(.055f,(float)Math.hypot(x-cx,y-cy)));
                else{cx=Math.max(0,Math.min(1,x-dx));cy=Math.max(0,Math.min(1,y-dy));}
                found=false;invalidate();moved.run();return true;
            default:return true;
        }
    }
}
