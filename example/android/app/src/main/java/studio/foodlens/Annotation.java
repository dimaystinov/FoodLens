package studio.foodlens;
import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;

final class Annotation extends View {
    private final MainActivity a;
    private final List<Polygons.Shape> shapes;
    private final Runnable save;
    private final Bitmap image;
    private final Paint p=new Paint(3);
    private Polygons.Shape draft;
    private TextView hint;
    private Dialog dialog;
    private final Deque<ArrayList<Polygons.Shape>> past=new ArrayDeque<>();
    Annotation(MainActivity a,Engine.Scan scan,List<Polygons.Shape> shapes,Runnable save){
        super(a);this.a=a;this.shapes=shapes;this.save=save;
        image=Bitmap.createBitmap(scan.pixels,512,512,Bitmap.Config.ARGB_8888);
    }
    void open(){
        dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
        LinearLayout root=a.group(false);root.setBackgroundColor(0xff101014);
        root.setPadding(a.dp(12),a.dp(44),a.dp(12),a.dp(44));root.setGravity(Gravity.CENTER_HORIZONTAL|Gravity.CENTER_VERTICAL);
        root.addView(a.text("Разметка",25,Color.WHITE,true));a.gap(root,10);
        hint=a.text("",15,0xffdddddf,false);hint.setGravity(Gravity.CENTER);root.addView(hint,-1,a.dp(58));
        int size=Math.min(getResources().getDisplayMetrics().widthPixels-a.dp(24),getResources().getDisplayMetrics().heightPixels-a.dp(335));
        root.addView(this,size,size);a.gap(root,12);
        LinearLayout controls=a.group(true);
        a.grow(controls,a.button("Обвести",0xff333338,Color.WHITE,()->{
            if(draft==null)a.select(i->{draft=new Polygons.Shape(i);update();});
        }),44);
        a.gap(controls,5);
        a.grow(controls,a.button("Отменить",0xff333338,Color.WHITE,()->{
            if(draft!=null)draft=null;else if(!past.isEmpty()){shapes.clear();shapes.addAll(past.pop());}update();
        }),44);
        root.addView(controls,-1,a.dp(44));a.gap(root,12);
        root.addView(a.button("Сохранить фото и разметку",0xff007aff,Color.WHITE,()->{
            if(draft!=null){a.toast("Завершите контур");return;}
            if(shapes.isEmpty()){
                new AlertDialog.Builder(a,android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setMessage("Отметить, что в выбранной области нет еды? Эта правка останется только в снимках на телефоне.")
                    .setNegativeButton("Отмена",null).setPositiveButton("Нет еды",(d,i)->{dialog.dismiss();save.run();}).show();
                return;
            }
            dialog.dismiss();save.run();
        }),-1,a.dp(50));a.gap(root,6);
        root.addView(a.button("Закрыть без сохранения",0,Color.WHITE,dialog::dismiss),-1,a.dp(40));
        dialog.setContentView(root);update();dialog.show();
    }
    void update(){
        hint.setText(draft==null?"Объектов • "+shapes.size()+"\nКоснитесь области для правки класса":"Обведите пальцем • "+a.food(draft.id));invalidate();
    }
    void checkpoint(){
        ArrayList<Polygons.Shape> copy=new ArrayList<>();
        for(Polygons.Shape s:shapes){Polygons.Shape b=new Polygons.Shape(s.id);b.points.addAll(s.points);copy.add(b);}
        past.push(copy);
    }
    @Override protected void onDraw(Canvas c){
        float k=getWidth()/128f;
        p.setColor(Color.WHITE);p.setStyle(Paint.Style.FILL);c.drawBitmap(image,null,new Rect(0,0,getWidth(),getHeight()),p);
        int n=0;
        for(int j=0;j<shapes.size()+(draft==null?0:1);j++){
            Polygons.Shape s=j<shapes.size()?shapes.get(j):draft;
            if(s.size()==0)continue;
            Path path=new Path();path.moveTo(s.x(0)*k,s.y(0)*k);float x=0,y=0;
            for(int i=0;i<s.size();i++){x+=s.x(i);y+=s.y(i);path.lineTo(s.x(i)*k,s.y(i)*k);}
            path.close();int color=Scope.colors[n++%6];p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(a.dp(1));c.drawPath(path,p);
            p.setStyle(Paint.Style.FILL);p.setAlpha(63);c.drawPath(path,p);
            p.setTextSize(a.dp(12));p.setShadowLayer(a.dp(3),0,0,Color.BLACK);p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);c.drawText(a.food(s.id),x*k/s.size(),y*k/s.size(),p);p.clearShadowLayer();
        }
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        float x=Math.min(128,Math.max(0,128*e.getX()/getWidth())),y=Math.min(128,Math.max(0,128*e.getY()/getHeight()));
        if(draft!=null){
            if(e.getActionMasked()==MotionEvent.ACTION_CANCEL){draft=null;update();return true;}
            draft.add(Math.round(x),Math.round(y));invalidate();
            if(e.getActionMasked()==MotionEvent.ACTION_UP){
                if(draft.size()>=3&&Math.abs(draft.area())>=5){checkpoint();shapes.add(draft);draft=null;}
                else{draft.points.clear();a.toast("Проведите пальцем по контуру");}update();
            }
        }else if(e.getActionMasked()==MotionEvent.ACTION_UP){
            for(int i=shapes.size()-1;i>=0;i--){
                Polygons.Shape s=shapes.get(i);
                if(!s.contains(x,y))continue;
                new AlertDialog.Builder(a).setTitle(a.food(s.id)).setItems(new String[]{"Заменить класс","Обвести заново","Удалить контур"},(d,j)->{
                    if(j==0)a.select(id->{checkpoint();s.id=id;update();});
                    else{checkpoint();shapes.remove(s);if(j==1)draft=new Polygons.Shape(s.id);update();}
                }).show();break;
            }
        }
        return true;
    }
}
