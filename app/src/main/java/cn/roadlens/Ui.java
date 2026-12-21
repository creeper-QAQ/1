package cn.roadlens;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

final class Ui {
    static final int INK=0xff102b28, DIM=0xff4d6661,GREEN=0xff00674f,LIME=0xffbaf58e,
        PAPER=0xfff1f4ef,WHITE=Color.WHITE,AMBER=0xffffce73,RED=0xffab392e,PALE=0xffdfebe4;
    final Context ctx;
    Ui(Context context){ctx=context;}
    int dp(int d){return Math.round(d*ctx.getResources().getDisplayMetrics().density);}
    GradientDrawable box(int color,int radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;}
    LinearLayout col(){LinearLayout l=new LinearLayout(ctx);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(ctx);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    LinearLayout card(LinearLayout parent){
        LinearLayout l=col();l.setPadding(dp(15),dp(14),dp(15),dp(14));l.setBackground(box(WHITE,18));add(parent,l,11);return l;
    }
    void add(LinearLayout l,View v,int top){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);l.addView(v,p);
    }
    void flex(LinearLayout l,View v){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(2),0,dp(2),0);l.addView(v,p);
    }
    TextView txt(String text,int sp,int color,boolean bold){
        TextView v=new TextView(ctx);v.setText(text);v.setTextColor(color);v.setTextSize(sp);
        if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);v.setLineSpacing(dp(2),1f);v.setIncludeFontPadding(false);return v;
    }
    TextView info(LinearLayout l,String s){TextView t=txt(s,14,DIM,false);add(l,t,6);return t;}
    void title(LinearLayout l,String s){add(l,txt(s,20,INK,true),6);}
    Button button(String text,int bg,int fg,Runnable action){
        Button b=new Button(ctx);b.setAllCaps(false);b.setTextSize(15);b.setTextColor(fg);b.setText(text);
        b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setMinWidth(0);b.setPadding(dp(6),dp(9),dp(6),dp(9));
        b.setTypeface(Typeface.DEFAULT_BOLD);b.setBackground(box(bg,13));b.setStateListAnimator(null);
        b.setOnClickListener(v->action.run());return b;
    }
    Button primary(String s,Runnable a){return button(s,GREEN,WHITE,a);}
    Button light(String s,Runnable a){return button(s,PALE,INK,a);}
    EditText field(LinearLayout l,String label,String text){
        info(l,label);EditText e=new EditText(ctx);e.setTextColor(INK);e.setTextSize(16);e.setSingleLine(true);e.setText(text);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(70)});
        add(l,e,3);return e;
    }
    void inset(View v){
        v.setOnApplyWindowInsetsListener((view,insets)->{
            view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
              insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        v.requestApplyInsets();
    }
    void say(String s){Toast.makeText(ctx,s,Toast.LENGTH_LONG).show();}
}
