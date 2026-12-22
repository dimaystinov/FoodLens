package studio.foodlens;

import android.app.AlertDialog;
import android.content.Context;
import android.text.*;
import android.widget.*;
import java.io.IOException;
import java.text.Collator;
import java.util.*;
import java.util.function.IntConsumer;

final class ProductPicker {
    private final MainActivity a;
    private final IntConsumer chosen;
    private final Context context;
    private final int theme=android.R.style.Theme_Material_Light_Dialog_Alert;

    ProductPicker(MainActivity a,IntConsumer chosen){
        this.a=a;this.chosen=chosen;
        context=new AlertDialog.Builder(a,theme).getContext();
    }

    private EditText input(String hint,int type){
        EditText field=new EditText(context);
        field.setSingleLine(true);field.setInputType(type);field.setHint(hint);
        return field;
    }

    void open(){
        Meal.Food[] foods=a.db;
        List<Integer> ids=new ArrayList<>(),visible=new ArrayList<>();
        for(int i=1;i<foods.length;i++)ids.add(i);
        Collator col=Collator.getInstance(new Locale("ru"));
        ids.sort(Comparator.comparing((Integer i)->foods[i].key==null)
            .thenComparing(i->foods[i].name,col));
        LinearLayout body=a.group(false);
        body.setPadding(a.dp(16),a.dp(8),a.dp(16),0);
        EditText search=input("Поиск по названию",InputType.TYPE_CLASS_TEXT);
        body.addView(search,-1,-2);
        ListView list=new ListView(context);
        ArrayAdapter<String> rows=new ArrayAdapter<>(context,android.R.layout.simple_list_item_1);
        list.setAdapter(rows);body.addView(list,-1,a.dp(310));
        AlertDialog dialog=new AlertDialog.Builder(a,theme).setTitle("Продукт").setView(body)
            .setNegativeButton("Отмена",null).create();
        TextWatcher filter=new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){
                String term=s.toString().trim().toLowerCase(Locale.ROOT);
                visible.clear();rows.setNotifyOnChange(false);rows.clear();
                rows.add("+  Свой продукт");
                for(int id:ids)if(foods[id].name.toLowerCase(Locale.ROOT).contains(term)){
                    visible.add(id);
                    rows.add(foods[id].name+(foods[id].key==null?"":"   ·   мой"));
                }
                rows.notifyDataSetChanged();
            }
        };
        search.addTextChangedListener(filter);filter.afterTextChanged(search.getText());
        list.setOnItemClickListener((v,row,i,id)->{
            dialog.dismiss();
            if(i==0)create(search.getText().toString().trim());
            else chosen.accept(visible.get(i-1));
        });
        dialog.show();
    }

    void create(String initial){
        LinearLayout body=a.group(false);
        body.setPadding(a.dp(22),a.dp(12),a.dp(22),0);
        ScrollView scroll=new ScrollView(context);scroll.addView(body);
        EditText name=input("Название",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setText(initial);body.addView(name,-1,-2);
        body.addView(a.text("Порция, г",14,MainActivity.MUTED,false));
        EditText weight=input("Вес в граммах",InputType.TYPE_CLASS_NUMBER);
        weight.setText("100");weight.setSelectAllOnFocus(true);body.addView(weight,-1,-2);
        a.gap(body,8);
        body.addView(a.text("На 100 г · необязательно",16,MainActivity.INK,true));
        String[] hints={"Энергия, ккал","Белки, г","Жиры, г","Углеводы, г"};
        EditText[] fields=new EditText[4];
        for(int i=0;i<4;i++){
            fields[i]=input(hints[i],InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
            body.addView(fields[i],-1,-2);
        }
        body.addView(a.text("Если оставить поле пустым, в итоге будет прочерк.",14,MainActivity.MUTED,false));
        AlertDialog dialog=new AlertDialog.Builder(a,theme).setTitle("Свой продукт").setView(scroll)
            .setNegativeButton("Отмена",null).setPositiveButton("Добавить",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            String title=name.getText().toString().trim();
            if(title.isEmpty()||title.length()>64){error(name,"Введите от 1 до 64 символов");return;}
            int grams=0;
            try{grams=Integer.parseInt(weight.getText().toString().trim());}catch(NumberFormatException ignored){}
            if(grams<1||grams>10000){error(weight,"От 1 до 10 000 г");return;}
            double[] values=new double[4];
            for(int i=0;i<4;i++){
                String s=fields[i].getText().toString().trim().replace(',','.');
                values[i]=Double.NaN;
                if(s.isEmpty())continue;
                int max=i==0?1000:100;
                try{values[i]=Double.parseDouble(s);}catch(NumberFormatException ignored){}
                if(!Double.isFinite(values[i])||values[i]<0||values[i]>max){
                    error(fields[i],"От 0 до "+max);return;
                }
            }
            int id;
            try{
                Meal.Food food=new Meal.Food(UUID.randomUUID().toString(),title,grams,values);
                id=a.dataset.add(food);
            }catch(IllegalArgumentException ex){error(fields[3],"Проверьте название и сумму БЖУ (до 100 г)");return;}
            catch(IOException ex){a.toast("Не удалось записать продукт");return;}
            a.refresh();dialog.dismiss();chosen.accept(id);
        });
    }

    private void error(EditText field,String message){
        field.requestFocus();field.setError(message);
    }
}
