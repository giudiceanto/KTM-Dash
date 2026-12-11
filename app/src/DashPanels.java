package it.antoniogiudice.ktm690dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shared dark maintenance/statistics sheet widgets. */
final class DashPanels {
    static final int BG=0xff101215, PANEL=0xff1b1f25, DIVIDER=0xff373e48;
    static final int WHITE=0xfff2f4f7, MUTED=0xffbbc2cc, ORANGE=0xffffad6c;
    final Activity context;
    DashPanels(Activity context) {this.context=context;}
    int dp(float v) {return Math.round(v*context.getResources().getDisplayMetrics().density);}
    boolean wide() {return context.getResources().getConfiguration().screenWidthDp>=610;}
    LinearLayout stack() {
        LinearLayout l=new LinearLayout(context);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    LinearLayout row() {
        LinearLayout l=new LinearLayout(context);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    TextView text(String value,int sp,int color,boolean bold) {
        TextView t=new TextView(context);
        t.setText(value);t.setTextSize(sp);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return t;
    }
    GradientDrawable shape(int color,int border,int rad) {
        GradientDrawable g=new GradientDrawable();
        g.setColor(color);g.setCornerRadius(dp(rad));if(border!=0)g.setStroke(dp(1),border);
        return g;
    }
    LinearLayout card(String title) {
        LinearLayout c=stack();
        c.setBackground(shape(PANEL,DIVIDER,11));
        c.setPadding(dp(13),dp(10),dp(13),dp(8));
        if(title!=null) {
            TextView heading=text(title,13,ORANGE,true);
            heading.setPadding(0,0,0,dp(6)); c.addView(heading);
        }
        return c;
    }
    void addCard(LinearLayout stack,LinearLayout card) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(8);stack.addView(card,lp);
    }
    void divider(LinearLayout target) {
        View v=new View(context);v.setBackgroundColor(DIVIDER);
        target.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));
    }
    View columns(LinearLayout left,LinearLayout right) {
        if(!wide()){
            LinearLayout list=stack();list.addView(left);list.addView(right);return list;
        }
        LinearLayout r=row();r.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(0,-2,1);
        l.rightMargin=dp(8);
        r.addView(left,l);r.addView(right,new LinearLayout.LayoutParams(0,-2,1));
        return r;
    }
    void entry(LinearLayout card,String title,String hint,Runnable action) {
        entry(card,title,hint,null,action);
    }

    void entry(LinearLayout card,String title,String hint,View quickControl,Runnable action) {
        LinearLayout r=row();
        r.setMinimumHeight(dp(50));r.setPadding(dp(2),dp(4),dp(2),dp(4));
        LinearLayout labels=stack();labels.addView(text(title,15,title.equals("Spie")?ORANGE:WHITE,true));
        labels.addView(text(hint,11,MUTED,false));
        r.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        if (quickControl != null) r.addView(quickControl);
        else r.addView(text("›",24,ORANGE,false));
        android.util.TypedValue selectable=new android.util.TypedValue();
        if(context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,selectable,true))
            r.setBackgroundResource(selectable.resourceId);
        r.setFocusable(true);r.setOnClickListener(v -> action.run());card.addView(r);
    }
    AlertDialog open(String title,String subtitle,View body,String action,Runnable onAction) {
        return open(title, subtitle, body, action, onAction, false);
    }

    AlertDialog open(String title,String subtitle,View body,String action,Runnable onAction,
                     boolean expandLandscape) {
        final AlertDialog dialog=new AlertDialog.Builder(context).create();
        LinearLayout outer=stack();outer.setBackground(shape(BG,DIVIDER,15));
        outer.setPadding(dp(15),dp(10),dp(15),dp(9));
        LinearLayout head=row();
        LinearLayout desc=stack();desc.addView(text(title,22,WHITE,true));
        if(subtitle!=null)desc.addView(text(subtitle,12,MUTED,false));
        head.addView(desc,new LinearLayout.LayoutParams(0,-2,1));
        if(action!=null)head.addView(button(action,true,onAction));
        head.addView(button("Chiudi",false,dialog::dismiss));
        outer.addView(head); View border=new View(context);border.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams borderLp=new LinearLayout.LayoutParams(-1,dp(1));
        borderLp.topMargin=dp(9);borderLp.bottomMargin=dp(9);outer.addView(border,borderLp);
        ScrollView scroll=new ScrollView(context);scroll.setFillViewport(false);scroll.addView(body);
        outer.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        dialog.setView(outer,0,0,0,0);dialog.show();
        Window win=dialog.getWindow();
        if(win!=null){
            win.setBackgroundDrawableResource(android.R.color.transparent);
            int width = context.getResources().getDisplayMetrics().widthPixels - dp(18);
            int height = context.getResources().getDisplayMetrics().heightPixels - dp(22);
            android.graphics.Rect bounds = context.getWindowManager().getCurrentWindowMetrics().getBounds();
            if (expandLandscape && bounds.width() > bounds.height()) {
                // In the Galaxy's immersive dashboard, keep a safe margin but reclaim
                // the navigation bar reserved by the dialog's default window policy.
                WindowManager.LayoutParams layout = win.getAttributes();
                layout.setFitInsetsTypes(layout.getFitInsetsTypes() & ~WindowInsets.Type.navigationBars());
                win.setAttributes(layout);
                height = bounds.height() - dp(18);
                WindowInsetsController insets = win.getInsetsController();
                if (insets != null) {
                    insets.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    insets.hide(WindowInsets.Type.navigationBars());
                }
            }
            win.setLayout(width, height);
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        return dialog;
    }
    TextView button(String label,boolean primary,Runnable action) {
        TextView b=text(label,13,primary?ORANGE:WHITE,true);
        b.setGravity(Gravity.CENTER);b.setMinimumHeight(dp(44));b.setMinWidth(dp(44));
        b.setPadding(dp(8),0,dp(8),0);
        b.setBackground(shape(primary?0xff30251e:0xff262a31,DIVIDER,7));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.leftMargin=dp(5);b.setLayoutParams(lp);
        b.setFocusable(true);b.setOnClickListener(v -> action.run());return b;
    }
}
