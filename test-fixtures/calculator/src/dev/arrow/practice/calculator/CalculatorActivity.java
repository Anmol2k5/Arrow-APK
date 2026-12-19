package dev.arrow.practice.calculator;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.HashMap;

public final class CalculatorActivity extends Activity {
    private final Keypad math = new Keypad();
    private final HashMap<String,Button> keys = new HashMap<>();
    private final String owner = "com.arrowcompanion.apk";
    private TextView display, expr;
    private Button review, done;
    private String ticket;
    private boolean approved;
    private long until;
    private boolean fresh() {long now=android.os.SystemClock.elapsedRealtime();return now<until && now>=until-120000L;}
    private boolean goodCaller() {
        return owner.equals(getCallingPackage()) && getPackageManager().checkSignatures(getPackageName(),owner)
                ==PackageManager.SIGNATURE_MATCH;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        boolean fromArrow="dev.arrow.practice.calculator.COMPUTE_VISIBLE".equals(getIntent().getAction());
        setResult(RESULT_CANCELED);
        if (fromArrow) {
            until=android.os.SystemClock.elapsedRealtime()+120000L;
            ticket=getIntent().getStringExtra("ticket");
            if (!goodCaller() || state!=null || ticket==null || !ticket.matches("[0-9a-f-]{36}") ||
                !"125 × 8".equals(getIntent().getStringExtra("expression"))) {finish();return;}
        }
        setTitle("Practice Calculator");
        ScrollView scroll=new ScrollView(this);LinearLayout box=new LinearLayout(this);box.setOrientation(1);
        box.setPadding(20,12,20,12);scroll.addView(box);setContentView(scroll);
        if(fromArrow){
            TextView notice=new TextView(this);notice.setText("Arrow requests one calculation: 125 × 8. Review before using this keypad. No personal data is requested.");box.addView(notice);
        }
        expr=new TextView(this); box.addView(expr);
        display=new TextView(this);display.setGravity(Gravity.END);display.setTextSize(32);box.addView(display);
        for(String[] row:new String[][]{{"7","8","9","÷"},{"4","5","6","×"},{"1","2","3","−"},{"0","Clear","=","+"}}){
            LinearLayout grid=new LinearLayout(this);box.addView(grid);
            for(String k:row){Button b=new Button(this);b.setText(k);b.setContentDescription("Calculator key "+k);
                b.setOnClickListener(v->{math.press(k);render();});keys.put(k,b);
                grid.addView(b,new LinearLayout.LayoutParams(0,-2,1));}
        }
        if(fromArrow) {
            review=new Button(this);review.setText("Approve entering 125 × 8");box.addView(review);
            review.setOnClickListener(v->{
                if(!fresh()){finish();return;}
                if(!goodCaller()||approved||!hasWindowFocus())return;
                approved=true;review.setEnabled(false);
                for(String k:new String[]{"Clear","1","2","5","×","8","="})keys.get(k).performClick();
            });
            done=new Button(this);done.setText("Return displayed result to Arrow");box.addView(done);
            done.setOnClickListener(v->{
                if(!fresh()){finish();return;}
                if(!approved||!goodCaller()||!hasWindowFocus()||!"125 × 8".contentEquals(expr.getText()))return;
                setResult(RESULT_OK,new Intent().putExtra("ticket",ticket)
                    .putExtra("expression",expr.getText().toString()).putExtra("displayed",display.getText().toString()));finish();
            });
            Button cancel=new Button(this);cancel.setText("Cancel calculator request");cancel.setOnClickListener(v->finish());box.addView(cancel);
        }
        render();
    }
    private void render(){
        expr.setText(math.expression());display.setText(math.display());
        // Only return the expression and value visibly shown in this independent Activity.
        if(done!=null)done.setEnabled(approved && "125 × 8".equals(math.expression()));
    }
}
