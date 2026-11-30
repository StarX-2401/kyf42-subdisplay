package org.kyf42.subtest;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Manual test UI plus a result log pane. */
public class MainActivity extends Activity {

    private TextView mOut;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        Button status = new Button(this);
        status.setText("status");
        status.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                run("status");
            }
        });

        Button notify = new Button(this);
        notify.setText("notify (custom layout)");
        notify.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                run("notify");
            }
        });

        Button cancel = new Button(this);
        cancel.setText("cancel");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                run("cancel");
            }
        });

        mOut = new TextView(this);
        mOut.setTextSize(11);
        mOut.setGravity(Gravity.START);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(mOut);

        root.addView(status);
        root.addView(notify);
        root.addView(cancel);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private void run(final String cmd) {
        append("> " + cmd);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    android.content.Intent i = new android.content.Intent(CmdReceiver.ACTION);
                    i.putExtra("cmd", cmd);
                    CmdReceiver.handle(MainActivity.this, i);
                    append("done " + cmd);
                } catch (Throwable t) {
                    append("FAIL " + cmd + ": " + t);
                }
            }
        }).start();
    }

    private void append(final String line) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                mOut.append(line + "\n");
            }
        });
    }
}
