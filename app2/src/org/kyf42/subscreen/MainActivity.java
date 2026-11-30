package org.kyf42.subscreen;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class MainActivity extends Activity {

    private static final int REQ_PICK = 101;

    private TextView status;
    private TextView videoLabel;
    private RadioGroup fpsGroup;
    private String videoUri;
    private int videoFps = 30;

    private final Handler handler = new Handler();
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateStatus();
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("SubScreen");
        title.setTextSize(26);
        root.addView(title);

        TextView blurb = new TextView(this);
        blurb.setText("128x36 outer OLED. Scenes, a video player and tilt toys, "
                + "driven directly through the Kyocera subdisplay service.");
        blurb.setTextSize(13);
        blurb.setAlpha(0.7f);
        blurb.setPadding(0, dp(4), 0, dp(12));
        root.addView(blurb);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        addButton(grid, "Clock", "clock");
        addButton(grid, "Starfield", "stars");
        addButton(grid, "Matrix", "matrix");
        addButton(grid, "Fire", "fire");
        addButton(grid, "Plasma", "plasma");
        addButton(grid, "Ball (tilt)", "ball");
        addButton(grid, "Pet", "pet");
        addButton(grid, "Invaders (tilt)", "invaders");
        addButton(grid, "Level (tilt)", "level");
        addButton(grid, "Reel (auto)", "reel");
        root.addView(grid);

        // ---- video player -------------------------------------------------
        TextView videoTitle = new TextView(this);
        videoTitle.setText("Video player");
        videoTitle.setTextSize(18);
        videoTitle.setPadding(0, dp(16), 0, dp(4));
        root.addView(videoTitle);

        videoLabel = new TextView(this);
        videoLabel.setText("No video selected");
        videoLabel.setTextSize(12);
        videoLabel.setAlpha(0.8f);
        root.addView(videoLabel);

        Button pick = new Button(this);
        pick.setAllCaps(false);
        pick.setText("Choose video...");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("video/*");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(i, REQ_PICK);
            }
        });
        root.addView(pick);

        fpsGroup = new RadioGroup(this);
        fpsGroup.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton r30 = new RadioButton(this);
        r30.setText("30 fps");
        r30.setId(30);
        r30.setChecked(true);
        RadioButton r60 = new RadioButton(this);
        r60.setText("60 fps");
        r60.setId(60);
        fpsGroup.addView(r30);
        fpsGroup.addView(r60);
        fpsGroup.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                videoFps = checkedId == 60 ? 60 : 30;
            }
        });
        root.addView(fpsGroup);

        LinearLayout videoRow = new LinearLayout(this);
        videoRow.setOrientation(LinearLayout.HORIZONTAL);
        Button play = new Button(this);
        play.setAllCaps(false);
        play.setText("Play");
        play.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (videoUri == null) {
                    Toast.makeText(MainActivity.this, "Choose a video first",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent i = new Intent(MainActivity.this, ScreenService.class);
                i.setAction(ScreenService.ACTION_VIDEO);
                i.putExtra(ScreenService.EXTRA_URI, videoUri);
                i.putExtra(ScreenService.EXTRA_FPS, videoFps);
                startForegroundService(i);
            }
        });
        Button stopVideo = new Button(this);
        stopVideo.setAllCaps(false);
        stopVideo.setText("Stop video");
        stopVideo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, ScreenService.class);
                i.setAction(ScreenService.ACTION_STOP_VIDEO);
                startForegroundService(i);
            }
        });
        videoRow.addView(play, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        videoRow.addView(stopVideo, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(videoRow);

        // ---- text marquee -------------------------------------------------
        TextView marqueeLabel = new TextView(this);
        marqueeLabel.setText("Scrolling text");
        marqueeLabel.setPadding(0, dp(14), 0, dp(4));
        root.addView(marqueeLabel);

        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setText("KYF42 SUB-SCREEN");
        root.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button send = new Button(this);
        send.setAllCaps(false);
        send.setText("Send text");
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                start("text", input.getText().toString());
            }
        });
        root.addView(send);

        // ---- display ownership -------------------------------------------
        Button sleep = new Button(this);
        sleep.setAllCaps(false);
        sleep.setText("Clock (keep the display alive)");
        sleep.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                start("clock", null);
            }
        });
        root.addView(sleep, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button reclaim = new Button(this);
        reclaim.setAllCaps(false);
        reclaim.setText("Re-claim display");
        reclaim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, ScreenService.class);
                i.setAction(ScreenService.ACTION_RECLAIM);
                startForegroundService(i);
            }
        });
        root.addView(reclaim);

        Button release = new Button(this);
        release.setAllCaps(false);
        release.setText("Release display (needs reboot)");
        release.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Release the display?")
                        .setMessage("This app owns the HAL buffer. After releasing it the "
                                + "stock clock cannot take it back until the phone is "
                                + "rebooted. Use 'Clock' instead to keep the screen alive.")
                        .setPositiveButton("Release", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                stopService(new Intent(MainActivity.this, ScreenService.class));
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });
        root.addView(release);

        status = new TextView(this);
        status.setTextSize(12);
        status.setPadding(0, dp(14), 0, dp(6));
        root.addView(status);

        TextView warn = new TextView(this);
        warn.setText("The app keeps the outer screen alive across scene changes, video "
                + "and lid open/close. It only releases the buffer on 'Release', after "
                + "which a reboot is required to restore the stock screen.");
        warn.setTextSize(11);
        warn.setAlpha(0.6f);
        root.addView(warn);

        setContentView(scroll);
        updateStatus();
    }

    private void addButton(GridLayout grid, String label, final String scene) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                start(scene, null);
            }
        });
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        grid.addView(b, lp);
    }

    private void start(String scene, String text) {
        Intent i = new Intent(this, ScreenService.class);
        i.setAction(ScreenService.ACTION_START);
        i.putExtra(ScreenService.EXTRA_SCENE, scene);
        if (text != null) {
            i.putExtra(ScreenService.EXTRA_TEXT, text);
        }
        startForegroundService(i);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri == null) {
                return;
            }
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            videoUri = uri.toString();
            videoLabel.setText("Selected: " + uri.getLastPathSegment());
        }
    }

    private void updateStatus() {
        if (status == null) {
            return;
        }
        String err = ScreenService.lastError;
        status.setText(String.format(Locale.US,
                "running=%s  scene=%s  render=%.1f fps  frames=%d%s",
                ScreenService.running, ScreenService.currentScene,
                ScreenService.measuredFps, ScreenService.framesSent,
                err.isEmpty() ? "" : "\nlast error: " + err));
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
