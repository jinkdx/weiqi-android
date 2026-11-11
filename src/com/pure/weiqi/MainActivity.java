package com.pure.weiqi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity implements BoardView.Listener {

    private static final int MODE_AI = 0;
    private static final int MODE_PVP = 1;
    private static final String[] DIFF_LABELS = {"入门", "初级", "中级", "高级", "大师"};
    private static final String[] SIZE_LABELS = {"9 路", "13 路", "19 路"};
    private static final int[] SIZE_VALUES = {9, 13, 19};

    private FrameLayout root;
    private FrameLayout menuHolder;
    private BoardView boardView;
    private LinearLayout panelTop;
    private TextView titleView, statusView, infoView;
    private LinearLayout navBar;
    private Button btnUndo, btnPass, btnHint, btnResign, btnSgf, btnOpt, btnRestart;
    private AlertDialog optionsDlg;

    private final Board board = new Board(19);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Engine sharedEngine;
    private final java.util.Random rnd = new java.util.Random();

    private int mode = MODE_AI;
    private int aiLevel = 2;
    private int humanSide = Board.BLACK;
    private int turn = Board.BLACK;

    private final ArrayList<HistoryEntry> history = new ArrayList<>();
    private int capturedB = 0, capturedW = 0;
    private int lastX = -1, lastY = -1;
    private boolean gameOver = false;
    private boolean thinking = false;
    private int searchToken = 0;
    private int bannerToken = 0;

    private Prefs prefs;
    private boolean soundOn = true;
    private boolean pvpRotated = false;
    private int moveSpeed = 1;

    private LinearLayout column;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Crash.init(this);
        Thread.setDefaultUncaughtExceptionHandler((thread, t) -> {
            Crash.record("未捕获异常 @" + thread.getName(), t);
            try {
                Intent i = new Intent(MainActivity.this, CrashActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(i);
            } catch (Throwable ignored) {
            }
        });
        prefs = new Prefs(this);
        soundOn = prefs.sound;
        aiLevel = prefs.level;
        humanSide = prefs.side;
        pvpRotated = prefs.rotated;
        moveSpeed = prefs.moveSpeed;
        buildUi();
        registerBackCallback();
        showMainMenu();
    }

    // ---------------- 返回键 ----------------

    private Object backCallback;

    private void registerBackCallback() {
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            android.window.OnBackInvokedCallback cb = this::handleBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            backCallback = cb;
        } catch (Throwable t) {
            Crash.record("注册返回回调", t);
        }
    }

    @Override
    protected void onDestroy() {
        if (backCallback != null && Build.VERSION.SDK_INT >= 33) {
            try {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                        (android.window.OnBackInvokedCallback) backCallback);
            } catch (Throwable ignored) {
            }
        }
        super.onDestroy();
    }

    private void handleBack() {
        boolean inGame = panelTop != null && panelTop.getVisibility() == View.VISIBLE;
        if (inGame) confirmExit();
        else {
            try { finishAffinity(); } catch (Throwable t) { finish(); }
        }
    }

    // ---------------- 界面 ----------------

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF2A1A0D);
        setContentView(root);

        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        panelTop = new LinearLayout(this);
        panelTop.setOrientation(LinearLayout.VERTICAL);
        panelTop.setPadding(dp(14), dp(10), dp(14), dp(6));
        panelTop.setBackgroundColor(0xFF33220F);
        column.addView(panelTop, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        panelTop.addView(row1);

        Button back = makeIconButton("‹");
        back.setOnClickListener(v -> {
            if (thinking) return;
            confirmExit();
        });
        row1.addView(back);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(10), 0, 0, 0);
        row1.addView(titleBox, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        titleView = new TextView(this);
        titleView.setTextColor(0xFFF3E5C8);
        titleView.setTextSize(16);
        titleView.setTypeface(Typeface.create("serif", Typeface.BOLD));
        titleBox.addView(titleView);

        statusView = new TextView(this);
        statusView.setTextColor(0xFFC0A883);
        statusView.setTextSize(12);
        titleBox.addView(statusView);

        btnOpt = makeIconButton("⚙");
        btnOpt.setOnClickListener(v -> showOptions());
        row1.addView(btnOpt);

        infoView = new TextView(this);
        infoView.setTextColor(0xFF9A8D77);
        infoView.setTextSize(11);
        infoView.setPadding(dp(2), dp(4), 0, 0);
        panelTop.addView(infoView);

        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setPadding(dp(8), dp(8), dp(8), dp(12));
        navBar.setBackgroundColor(0xFF33220F);
        navBar.setGravity(Gravity.CENTER);

        btnUndo = makeBarButton("悔棋");
        btnUndo.setOnClickListener(v -> undoMove());
        navBar.addView(btnUndo, barLp());

        btnPass = makeBarButton("虚手");
        btnPass.setOnClickListener(v -> {
            if (isHumanTurn() && !thinking && !gameOver) applyPass(turn);
        });
        navBar.addView(btnPass, barLp());

        btnHint = makeBarButton("提示");
        btnHint.setOnClickListener(v -> doHint());
        navBar.addView(btnHint, barLp());

        btnResign = makeBarButton("认输");
        btnResign.setOnClickListener(v -> resign());
        navBar.addView(btnResign, barLp());

        btnSgf = makeBarButton("棋谱");
        btnSgf.setOnClickListener(v -> showSgfDialog());
        navBar.addView(btnSgf, barLp());

        btnRestart = makeBarButton("重开");
        btnRestart.setOnClickListener(v -> newGame(mode, aiLevel, humanSide, prefs.size));
        navBar.addView(btnRestart, barLp());

        boardView = new BoardView(this);
        boardView.setListener(this);
        boardView.setMoveSpeed(moveSpeed);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        column.addView(boardView, bp);
        column.addView(navBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Snd.init(this);
        Snd.setEnabled(this, soundOn);
    }

    private LinearLayout.LayoutParams barLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        return lp;
    }

    private Button makeIconButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(20);
        b.setTextColor(0xFFF3E5C8);
        b.setPadding(0, 0, 0, dp(2));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF55402A);
        gd.setCornerRadius(dp(10));
        b.setBackground(gd);
        b.setMinWidth(dp(36));
        b.setMinimumWidth(dp(36));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
        b.setLayoutParams(lp);
        return b;
    }

    private Button makeBarButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(0xFFF3E5C8);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF55402A);
        gd.setCornerRadius(dp(12));
        gd.setStroke(dp(1), 0xFF6B5236);
        b.setBackground(gd);
        b.setPadding(dp(2), dp(8), dp(2), dp(8));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setHeight(dp(50));
        return b;
    }

    // ---------------- 主菜单 ----------------

    private void showMainMenu() {
        searchToken++;
        thinking = false;
        gameOver = true;
        boardView.setInteractive(false);
        panelTop.setVisibility(View.GONE);
        navBar.setVisibility(View.GONE);
        boardView.setVisibility(View.GONE);
        if (menuHolder != null && menuHolder.getParent() != null) root.removeView(menuHolder);
        menuHolder = new FrameLayout(this);
        root.addView(menuHolder, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(22), dp(36), dp(22), dp(28));
        sv.addView(wrap);
        menuHolder.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView logo = new TextView(this);
        logo.setText("围棋");
        logo.setTextSize(34);
        logo.setTextColor(0xFFF0DCB0);
        logo.setTypeface(Typeface.create("serif", Typeface.BOLD));
        logo.setGravity(Gravity.CENTER);
        wrap.addView(logo);

        TextView sub = new TextView(this);
        sub.setText("纯净离线版 · 打开即玩");
        sub.setTextSize(13);
        sub.setTextColor(0xFFB49B77);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(6), 0, dp(26));
        wrap.addView(sub);

        BoardView thumb = new BoardView(this);
        Board tb = new Board(19);
        thumb.setBoard(tb);
        thumb.setInteractive(false);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220));
        tp.setMargins(0, 0, 0, dp(20));
        wrap.addView(thumb, tp);

        wrap.addView(menuBig("人机对战", "和电脑下一盘 · 难度与执子在棋局内设置", () -> newGame(MODE_AI, prefs.level, prefs.side, prefs.size)));
        wrap.addView(menuBig("双人对战", "同一台手机，两人轮流落子", () -> newGame(MODE_PVP, 0, Board.BLACK, prefs.size)));
        wrap.addView(menuBig("棋谱 SGF", "导出 / 复制 / 导入棋谱，保存或复盘棋局", this::showSgfDialog));
        wrap.addView(menuBig("玩法说明", "落子、提子、数子规则一览", this::showHelp));
        wrap.addView(menuBig("诊断信息", "查看上次崩溃原因，便于排查问题", () -> {
            Intent i = new Intent(MainActivity.this, CrashActivity.class);
            startActivity(i);
        }));

        TextView foot = new TextView(this);
        foot.setText("v2.2 · 全离线运行 · 无广告 · 无登录 · 不收集任何信息");
        foot.setTextSize(11);
        foot.setTextColor(0xFF8A7458);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(22), 0, dp(8));
        wrap.addView(foot);
    }

    private View menuBig(String title, String desc, Runnable action) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF3D2A18);
        gd.setCornerRadius(dp(14));
        gd.setStroke(dp(1), 0xFF5A412A);
        box.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(12));
        box.setLayoutParams(lp);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(18);
        t.setTextColor(0xFFF0DCB0);
        t.setTypeface(Typeface.create("serif", Typeface.BOLD));
        box.addView(t);

        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(12);
        d.setTextColor(0xFFB49B77);
        d.setPadding(0, dp(3), 0, 0);
        box.addView(d);

        box.setOnClickListener(v -> action.run());
        return box;
    }

    // ---------------- 选项抽屉 ----------------

    private void showOptions() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(10));

        // 形势判断
        box.addView(menuRow("形势判断", "按面积法估算当前双方实空（参考）", () -> {
            if (optionsDlg != null) optionsDlg.dismiss();
            showEstimate();
        }));

        if (mode == MODE_AI) {
            TextView hl = new TextView(this);
            hl.setText("难度（改后即时生效）");
            hl.setTextSize(13);
            hl.setTextColor(0xFFB49B77);
            hl.setPadding(0, dp(12), 0, 0);
            box.addView(hl);
            box.addView(makeSeg(DIFF_LABELS, aiLevel, idx -> {
                aiLevel = idx;
                prefs.level = idx;
                prefs.save();
                updateStatus();
            }));

            // 实战练习（电脑让子 / 受让）
            TextView hh = new TextView(this);
            hh.setText("实战练习（电脑让子 · 你执白先行）");
            hh.setTextSize(13);
            hh.setTextColor(0xFFB49B77);
            hh.setPadding(0, dp(12), 0, 0);
            box.addView(hh);
            int[] HVALS = {0, 2, 4, 6, 9};
            String[] HLAB = {"关", "让2子", "让4子", "让6子", "让9子"};
            int hic = 0;
            for (int i = 0; i < HVALS.length; i++) if (HVALS[i] == prefs.handicap) hic = i;
            box.addView(makeSeg(HLAB, hic + 1, idx -> {
                int hv = HVALS[idx - 1];
                prefs.handicap = hv;
                prefs.side = (hv > 0) ? Board.WHITE : Board.BLACK;
                prefs.save();
                humanSide = (hv > 0) ? Board.WHITE : prefs.side;
                newGame(MODE_AI, aiLevel, humanSide, prefs.size);
                Toast.makeText(MainActivity.this,
                        hv > 0 ? ("实战练习：电脑让 " + hv + " 子，你执白先行")
                               : "已关闭实战练习（恢复执黑先行）",
                        Toast.LENGTH_SHORT).show();
                if (optionsDlg != null) optionsDlg.dismiss();
            }));

            if (prefs.handicap == 0) {
            TextView hs = new TextView(this);
            hs.setText("执子先行（切换将重开本局）");
            hs.setTextSize(13);
            hs.setTextColor(0xFFB49B77);
            hs.setPadding(0, dp(12), 0, 0);
            box.addView(hs);
            box.addView(makeSeg(new String[]{"执黑先行", "执白后行"},
                    humanSide == Board.BLACK ? 1 : 2, idx -> {
                        int side = idx == 1 ? Board.BLACK : Board.WHITE;
                        if (side != humanSide) {
                            humanSide = side;
                            prefs.side = side;
                            prefs.save();
                            newGame(MODE_AI, aiLevel, humanSide, prefs.size);
                            Toast.makeText(MainActivity.this,
                                    side == Board.BLACK ? "已切换为执黑先行，重新开局" : "已切换为执白后行，重新开局",
                                    Toast.LENGTH_SHORT).show();
                            if (optionsDlg != null) optionsDlg.dismiss();
                        }
                    }));
            }
        }

        TextView hsize = new TextView(this);
        hsize.setText("棋盘路数（切换将重开本局）");
        hsize.setTextSize(13);
        hsize.setTextColor(0xFFB49B77);
        hsize.setPadding(0, dp(12), 0, 0);
        box.addView(hsize);
        int sizeSel = 1;
        for (int i = 0; i < SIZE_VALUES.length; i++) if (SIZE_VALUES[i] == prefs.size) sizeSel = i + 1;
        box.addView(makeSeg(SIZE_LABELS, sizeSel, idx -> {
            int sz = SIZE_VALUES[idx - 1];
            if (sz != prefs.size) {
                prefs.size = sz;
                prefs.save();
                newGame(mode, aiLevel, humanSide, sz);
                Toast.makeText(MainActivity.this, "已切换为 " + SIZE_LABELS[idx - 1] + "，重新开局", Toast.LENGTH_SHORT).show();
                if (optionsDlg != null) optionsDlg.dismiss();
            }
        }));

        TextView hsound = new TextView(this);
        hsound.setText("音效");
        hsound.setTextSize(13);
        hsound.setTextColor(0xFFB49B77);
        hsound.setPadding(0, dp(12), 0, 0);
        box.addView(hsound);
        box.addView(makeToggle("音效开关", soundOn, on -> {
            soundOn = on;
            prefs.sound = on;
            prefs.save();
            Snd.setEnabled(this, on);
        }));

        TextView hsp = new TextView(this);
        hsp.setText("落子动画速度（看不清可调慢）");
        hsp.setTextSize(13);
        hsp.setTextColor(0xFFB49B77);
        hsp.setPadding(0, dp(12), 0, 0);
        box.addView(hsp);
        box.addView(makeSeg(new String[]{"慢", "中", "快"},
                moveSpeed == 0 ? 1 : (moveSpeed == 2 ? 3 : 2), idx -> {
                    moveSpeed = idx == 1 ? 0 : (idx == 3 ? 2 : 1);
                    prefs.moveSpeed = moveSpeed;
                    prefs.save();
                    boardView.setMoveSpeed(moveSpeed);
                }));

        if (mode == MODE_PVP) {
            TextView hrot = new TextView(this);
            hrot.setText("旋转棋盘（面对面时开启）");
            hrot.setTextSize(13);
            hrot.setTextColor(0xFFB49B77);
            hrot.setPadding(0, dp(12), 0, 0);
            box.addView(hrot);
            box.addView(makeToggle("棋盘旋转180°", pvpRotated, on -> {
                pvpRotated = on;
                prefs.rotated = on;
                prefs.save();
                boardView.setFlipped(on);
            }));
        }

        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(mode == MODE_AI ? "对局选项" : "选项")
                .setView(box)
                .setPositiveButton("完成", null)
                .create();
        optionsDlg = dlg;
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private View menuRow(String title, String desc, Runnable action) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF3D2A18);
        gd.setCornerRadius(dp(12));
        gd.setStroke(dp(1), 0xFF5A412A);
        box.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(10), 0, dp(2));
        box.setLayoutParams(lp);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(16);
        t.setTextColor(0xFFF0DCB0);
        t.setTypeface(Typeface.create("serif", Typeface.BOLD));
        box.addView(t);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(12);
        d.setTextColor(0xFFB49B77);
        d.setPadding(0, dp(3), 0, 0);
        box.addView(d);
        box.setOnClickListener(v -> action.run());
        return box;
    }

    private LinearLayout makeSeg(String[] labels, int selected, IntCho cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, 0);
        Button[] btns = new Button[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i + 1;
            Button b = new Button(this);
            b.setText(labels[i]);
            b.setAllCaps(false);
            b.setTextSize(13);
            b.setHeight(dp(40));
            b.setPadding(dp(4), 0, dp(4), 0);
            btns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            row.addView(b, lp);
            b.setOnClickListener(v -> {
                cb.choose(idx);
                for (int j = 0; j < btns.length; j++) paintSeg(btns[j], j + 1 == idx);
            });
        }
        for (int j = 0; j < btns.length; j++) paintSeg(btns[j], j + 1 == selected);
        return row;
    }

    private void paintSeg(Button b, boolean sel) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(sel ? 0xFF8A5A28 : 0xFF55402A);
        g.setCornerRadius(dp(8));
        g.setStroke(dp(1), 0xFF6B5236);
        b.setBackground(g);
        b.setTextColor(sel ? 0xFFF7E9CC : 0xFFF3E5C8);
    }

    private LinearLayout makeToggle(String label, boolean checked, BoolCho cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, 0);
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(15);
        t.setTextColor(0xFFF3E5C8);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button tg = new Button(this);
        tg.setAllCaps(false);
        tg.setTextSize(14);
        tg.setHeight(dp(40));
        tg.setPadding(dp(20), 0, dp(20), 0);
        final boolean[] st = {checked};
        Runnable paint = () -> {
            GradientDrawable g = new GradientDrawable();
            g.setColor(st[0] ? 0xFF3E7D4A : 0xFF55402A);
            g.setCornerRadius(dp(8));
            g.setStroke(dp(1), 0xFF6B5236);
            tg.setBackground(g);
            tg.setTextColor(0xFFF3E5C8);
            tg.setText(st[0] ? "开" : "关");
        };
        paint.run();
        tg.setOnClickListener(v -> {
            st[0] = !st[0];
            paint.run();
            cb.choose(st[0]);
        });
        row.addView(tg);
        return row;
    }

    private interface IntCho { void choose(int idx); }
    private interface BoolCho { void choose(boolean on); }

    private void showHelp() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(12), dp(18), dp(12));

        box.addView(tutHeader("围棋怎么玩 · 入门教程"));
        box.addView(tutBody("本应用完全离线。黑棋先走，双方轮流在交叉点落子。" +
                "新手建议先从 9 路或 13 路开始（可在「选项 → 棋盘路数」切换），一局时间短、规则好掌握，再挑战标准 19 路。"));

        box.addView(tutHeader("一、棋盘与棋子"));
        box.addView(tutBody("· 棋盘是横竖线交叉的网格，棋子下在“交叉点”上，而不是格子里面。\n" +
                "· 标准盘 19×19 共 361 个交叉点；本应用还提供 9 路（81 点）、13 路（169 点）。\n" +
                "· 棋子分黑、白两色。空盘开局，黑棋先走，之后双方交替落子，每次只下一子。"));

        box.addView(tutHeader("二、气（最核心的概念）"));
        box.addView(tutBody("· 一颗棋子“上下左右”相邻的空交叉点，就是它的“气”。\n" +
                "· 一颗孤零零的棋子有 4 口气；靠在边上的少、落在角上的更少。\n" +
                "· 多颗同色棋子连在一起（相邻的）算一块，它们共享气。\n" +
                "· 当一块棋子“一口气都不剩”时，就要被从棋盘上拿走（被提掉）。"));

        box.addView(tutHeader("三、如何提子"));
        box.addView(tutBody("· 你落一子后，如果让对方某一块棋子因此彻底没气了，就把那一块全部提掉，算作你的“提子”。\n" +
                "· 例如：白棋的一颗子周围三口气都被黑棋占了，黑棋落下最后一口气 —— 白子被提走。\n" +
                "· 顶部信息栏会实时显示“黑提 X · 白提 Y”，方便你了解战况。"));

        box.addView(tutHeader("四、禁着点（自杀）"));
        box.addView(tutBody("· 不能下在一个“既没气、又提不掉对方子”的点上（那等于自己送死），这种点叫禁着点，不被允许。\n" +
                "· 例外：如果你落子后立刻提掉对方棋子、让自己重新有了气，那么这手是合法的。"));

        box.addView(tutHeader("五、打劫（最容易困惑的规则）"));
        box.addView(tutBody("· 有一种特殊的“提一子—回提一子”的循环局面。为了防止双方无限来回提，规则规定：\n" +
                "  刚被你提掉的那颗单子，对方不能“下一手立刻回提”。\n" +
                "· 正确走法：对方需先到别处走一手（应手），如果你不应，他才能回提那颗子。\n" +
                "· 本应用会在你误点“立即回提”的位置提示“打劫禁着：此处暂不能落子”。"));

        box.addView(tutHeader("六、眼与活棋（基础）"));
        box.addView(tutBody("· 一块棋子围住的、且完全属于自己的空点，叫“眼”。\n" +
                "· 一块棋如果做出“两只真眼”，对手永远无法把它提掉（称为活棋）——这是中盘战斗“做活”的目的。\n" +
                "· 想进一步了解，可搜索“围棋 活棋 两眼”，本教程不展开。"));

        box.addView(tutHeader("七、如何结束（终局与数子）"));
        box.addView(tutBody("· 当双方都觉得没地方可下时，用底部「虚手」按钮停一手；双方连续两次虚手即自动终局。\n" +
                "· 本应用按“数目法”结算：你的得分 = 盘上你棋子的数量 + 你完全包围的空点（目）。\n" +
                "· 白方因后手，额外贴 7.5 目（补偿先手优势）。得分高者获胜。\n" +
                "· 终局会弹出结果：双方目数与胜负差距。也可随时在「选项 → 形势判断」查看实时估算。"));

        box.addView(tutHeader("八、本应用功能速查"));
        box.addView(tutBody("· 悔棋：撤回一步（人机模式会连同电脑一手一起退回到你走棋前）。\n" +
                "· 虚手：停一手，轮到对方；双方连续虚手即终局数子。\n" +
                "· 提示：让 AI 推荐一手并高亮显示，适合卡壳时参考。\n" +
                "· 认输：直接判对方获胜，省去收官。\n" +
                "· 形势判断：按面积法估算当前双方实空（未终局仅供参考）。\n" +
                "· 棋谱 SGF：查看、复制当前棋谱，或粘贴 SGF 文本导入复盘。\n" +
                "· 选项：难度、执子先行、棋盘路数、音效、动画速度、双人旋转棋盘。"));

        box.addView(tutHeader("九、关于"));
        box.addView(tutBody("· 本应用完全离线运行，无广告、无登录、不联网、不收集任何个人信息。\n" +
                "· 想快速上手，强烈建议从 9 路开始：规则清晰、几分钟一局。"));

        sv.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("围棋教程")
                .setView(sv)
                .setPositiveButton("开始下棋", null)
                .show();
    }

    private TextView tutHeader(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(16);
        v.setTextColor(0xFFF0DCB0);
        v.setTypeface(Typeface.create("serif", Typeface.BOLD));
        v.setPadding(0, dp(12), 0, dp(3));
        return v;
    }

    private TextView tutBody(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(13);
        v.setTextColor(0xFFD8C6A6);
        v.setLineSpacing(0f, 1.28f);
        v.setPadding(0, dp(1), 0, dp(4));
        return v;
    }

    // ---------------- 棋局控制 ----------------

    private void newGame(int m, int level, int side, int size) {
        newGame(m, level, side, size, true);
    }

    private void newGame(int m, int level, int side, int size, boolean autoStartAi) {
        searchToken++;
        mode = m;
        if (m == MODE_AI) {
            aiLevel = level;
            humanSide = (prefs.handicap > 0) ? Board.WHITE : side;
        } else {
            humanSide = -1; // 双方均可操作
        }
        board.setSize(size);
        board.clear();
        // 实战练习：电脑（黑）先在星位摆让子，玩家（白）随后先行
        if (m == MODE_AI && prefs.handicap > 0) {
            int[] hp = handicapPoints(size, prefs.handicap);
            for (int i = 0; i + 1 < hp.length; i += 2) {
                board.stones[board.idx(hp[i], hp[i + 1])] = Board.BLACK;
            }
        }
        history.clear();
        capturedB = 0;
        capturedW = 0;
        lastX = lastY = -1;
        turn = (m == MODE_AI && prefs.handicap > 0) ? Board.WHITE : Board.BLACK;
        gameOver = false;
        thinking = false;

        boardView.setBoard(board);
        boardView.setFlipped(m == MODE_PVP && pvpRotated);
        boardView.setInteractive(true);
        showGameChrome();
        Crash.step("开局 mode=" + m + " level=" + level + " size=" + size);
        updateStatus();
        if (autoStartAi && mode == MODE_AI && humanSide != turn) startAiTurn();
    }

    /** 让子模式下电脑（黑）应摆放的星位坐标序列（x,y 交替），按常见让子顺序。 */
    private int[] handicapPoints(int size, int n) {
        int[][] all;
        if (size >= 19) {
            all = new int[][]{{3, 3}, {15, 15}, {3, 15}, {15, 3}, {9, 9}, {3, 9}, {9, 3}, {15, 9}, {9, 15}};
        } else if (size >= 13) {
            all = new int[][]{{3, 3}, {9, 9}, {3, 9}, {9, 3}, {6, 6}, {3, 6}, {6, 3}, {9, 6}, {6, 9}};
        } else {
            all = new int[][]{{2, 2}, {6, 6}, {2, 6}, {6, 2}, {4, 4}, {2, 4}, {4, 2}, {6, 4}, {4, 6}};
        }
        int[] out = new int[Math.min(n, all.length) * 2];
        int k = 0;
        for (int i = 0; i < n && i < all.length; i++) {
            out[k++] = all[i][0];
            out[k++] = all[i][1];
        }
        return out;
    }

    private void showGameChrome() {
        if (menuHolder != null && menuHolder.getParent() != null) {
            root.removeView(menuHolder);
            menuHolder = null;
        }
        panelTop.setVisibility(View.VISIBLE);
        navBar.setVisibility(View.VISIBLE);
        boardView.setVisibility(View.VISIBLE);
        boardView.setInteractive(true);
    }

    private void updateStatus() {
        if (mode == MODE_PVP) {
            titleView.setText("双人对战");
            statusView.setText(gameOver ? "对局结束" : ("轮到" + colorName(turn) + (board.passes > 0 ? " · 对方已虚手" : "")));
        } else {
            titleView.setText("人机对战 · " + levelName(aiLevel));
            if (gameOver) {
                statusView.setText("对局结束");
            } else if (thinking) {
                statusView.setText("电脑思考中…");
            } else {
                statusView.setText(turn == humanSide ? "轮到你（" + colorName(turn) + "）" : "电脑行棋…");
            }
        }
        infoView.setText("第 " + history.size() + " 手 · 黑提 " + capturedB + " · 白提 " + capturedW + " · 贴目 " + Board.KOMI);
        btnUndo.setEnabled(history.size() > 0 && !thinking && !gameOver);
        btnHint.setEnabled(!thinking && !gameOver);
        btnPass.setEnabled(!thinking && !gameOver);
        btnResign.setEnabled(!gameOver && history.size() > 0);
        btnSgf.setEnabled(true);
        btnUndo.setAlpha(history.size() > 0 && !thinking && !gameOver ? 1f : 0.45f);
        btnHint.setAlpha(!thinking && !gameOver ? 1f : 0.45f);
        btnPass.setAlpha(!thinking && !gameOver ? 1f : 0.45f);
        btnResign.setAlpha(!gameOver && history.size() > 0 ? 1f : 0.45f);
        btnSgf.setAlpha(1f);
    }

    private String colorName(int c) { return c == Board.BLACK ? "黑方" : "白方"; }
    private String levelName(int lv) {
        return DIFF_LABELS[Math.max(0, Math.min(DIFF_LABELS.length - 1, lv))];
    }

    // ---------------- 落子 / 虚手 ----------------

    private boolean isHumanTurn() {
        if (gameOver || thinking) return false;
        if (mode == MODE_PVP) return true;
        return turn == humanSide;
    }

    @Override
    public void onTap(int x, int y) {
        if (isHumanTurn()) {
            if (board.stones[board.idx(x, y)] != Board.EMPTY) Snd.tap(this);
            else if (board.idx(x, y) == board.koPoint) Toast.makeText(this, "打劫禁着：此处暂不能落子", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onPlace(int x, int y) {
        if (!isHumanTurn()) return;
        if (board.stones[board.idx(x, y)] != Board.EMPTY) return;
        if (board.idx(x, y) == board.koPoint) {
            Toast.makeText(this, "打劫禁着：此处暂不能落子", Toast.LENGTH_SHORT).show();
            return;
        }
        applyMove(x, y, turn);
    }

    private void applyMove(int x, int y, int color) {
        if (board.stones[board.idx(x, y)] != Board.EMPTY) return;
        pushHistory(x, y, color, false);
        ArrayList<Integer> caps = new ArrayList<>();
        int cap = board.play(x, y, color, caps);
        if (cap < 0) {
            history.remove(history.size() - 1);
            return; // 非法（理论不会发生，已在前端拦截）
        }
        if (color == Board.BLACK) capturedB += cap; else capturedW += cap;
        turn = Board.opposite(color);
        lastX = x; lastY = y;
        Crash.step("落子 " + colorName(color) + " (" + (x + 1) + "," + (y + 1) + ") 提" + cap);
        boardView.setLastMove(x, y);
        boardView.clearHint(); // 落子后清除提示残影

        final int c = color, cp = cap;
        Runnable onDone = () -> {
            boardView.setInteractive(!gameOver && isHumanTurn());
            if (cp > 0) Snd.capture(this); else Snd.move(this);
            showMoveBanner(colorName(c) + " 落子 (" + (x + 1) + "," + (y + 1) + ")" + (cp > 0 ? " 提" + cp + "子" : ""));
            afterMove(c);
        };
        boardView.animatePlace(x, y, color, caps, onDone);
    }

    private void afterMove(int color) {
        if (gameOver) return;
        if (mode == MODE_AI && turn != humanSide) startAiTurn();
    }

    private void applyPass(int who) {
        if (board.stones.length == 0) return;
        pushHistory(-1, -1, who, true);
        board.passes++;
        Crash.step("虚手 " + colorName(who));
        turn = Board.opposite(who);
        lastX = lastY = -1;
        showMoveBanner(colorName(who) + " 虚手");
        Snd.tap(this);
        updateStatus();
        if (board.passes >= 2) {
            endGame();
            return;
        }
        boardView.setInteractive(!gameOver && isHumanTurn());
        if (mode == MODE_AI && turn != humanSide) startAiTurn();
    }

    private void pushHistory(int x, int y, int color, boolean passed) {
        HistoryEntry he = new HistoryEntry();
        he.snap = board.clone();
        he.turn = turn;
        he.capB = capturedB;
        he.capW = capturedW;
        he.lastX = lastX;
        he.lastY = lastY;
        he.passed = passed;
        he.x = x; he.y = y; he.color = color;
        history.add(he);
    }

    private void endGame() {
        gameOver = true;
        boardView.setInteractive(false);
        double[] sc = board.score();
        double black = sc[0], white = sc[1];
        String winner = black > white ? "黑方胜" : (white > black ? "白方胜" : "和棋");
        double diff = Math.abs(black - white);
        String msg = "黑 " + fmt(black) + " 目　白 " + fmt(white) + " 目（含贴目7.5）\n"
                + colorName(black > white ? Board.BLACK : Board.WHITE) + "胜 " + fmt(diff) + " 目";
        new AlertDialog.Builder(this)
                .setTitle("终局 · " + winner)
                .setMessage(msg)
                .setPositiveButton("再来一局", (d, w) -> newGame(mode, aiLevel, humanSide, prefs.size))
                .setNegativeButton("返回菜单", (d, w) -> showMainMenu())
                .setCancelable(false)
                .show();
        updateStatus();
    }

    private String fmt(double v) {
        return (v == (long) v) ? String.valueOf((long) v) : String.format("%.1f", v);
    }

    // ---------------- 认输 ----------------

    private void resign() {
        if (gameOver || history.isEmpty()) {
            Toast.makeText(this, "对局尚未开始", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("认输")
                .setMessage(colorName(turn) + " 认输，对方获胜？")
                .setPositiveButton("认输", (d, w) -> {
                    gameOver = true;
                    boardView.setInteractive(false);
                    int winner = Board.opposite(turn);
                    String msg = colorName(turn) + "认输 · " + colorName(winner) + "胜";
                    new AlertDialog.Builder(this)
                            .setTitle("对局结束")
                            .setMessage(msg)
                            .setPositiveButton("再来一局", (dd, ww) -> newGame(mode, aiLevel, humanSide, prefs.size))
                            .setNegativeButton("返回菜单", (dd, ww) -> showMainMenu())
                            .setCancelable(false)
                            .show();
                    updateStatus();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------- 形势判断 ----------------

    private void showEstimate() {
        double[] sc = board.score();
        double black = sc[0], white = sc[1];
        String lead = black > white ? "黑方领先 " + fmt(black - white) + " 目"
                : (white > black ? "白方领先 " + fmt(white - black) + " 目" : "双方均势");
        String msg = "黑 " + fmt(black) + " 目\n白 " + fmt(white) + " 目（含贴目 " + Board.KOMI + "）\n\n"
                + lead + "\n\n（面积法估算，未终局时仅供参考）";
        new AlertDialog.Builder(this)
                .setTitle("形势判断")
                .setMessage(msg)
                .setPositiveButton("知道了", null)
                .show();
    }

    // ---------------- 电脑思考 ----------------

    private void startAiTurn() {
        if (gameOver) return;
        thinking = true;
        updateStatus();
        boardView.setInteractive(false);
        final int token = ++searchToken;
        final int side = turn;
        final int level = aiLevel;
        Crash.step("AI开始 side=" + side + " level=" + level);
        final Board snapshot = board.clone();
        Thread t = new Thread(() -> {
            int mv = -1;
            long t0 = System.currentTimeMillis();
            try {
                if (sharedEngine == null) sharedEngine = new Engine();
                mv = sharedEngine.search(level, side, snapshot);
            } catch (Throwable ex) {
                Crash.record("AI搜索", ex);
            }
            long cost = System.currentTimeMillis() - t0;
            long wait = Math.max(0, 350 - cost);
            if (wait > 0) {
                try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
            }
            final int m = mv;
            ui.post(() -> {
                try {
                    if (token != searchToken) return;
                    thinking = false;
                    if (m == Engine.PASS) { applyPass(side); return; }
                    if (m < 0) { updateStatus(); return; }
                    int x = m & 0xFF, y = (m >> 8) & 0xFF;
                    Crash.step("AI落子 (" + (x + 1) + "," + (y + 1) + ")");
                    applyMove(x, y, side);
                } catch (Throwable ex) {
                    Crash.record("AI落子", ex);
                }
            });
        }, "ai-think");
        t.setPriority(Thread.NORM_PRIORITY);
        t.start();
    }

    // ---------------- 悔棋 / 提示 ----------------

    private void undoMove() {
        if (thinking || history.isEmpty()) return;
        if (mode == MODE_AI) {
            while (!history.isEmpty()) {
                HistoryEntry he = history.remove(history.size() - 1);
                restoreFrom(he);
                if (turn == humanSide) break;
            }
        } else {
            HistoryEntry he = history.remove(history.size() - 1);
            restoreFrom(he);
        }
        gameOver = false;
        searchToken++;
        boardView.setBoard(board);
        boardView.setLastMove(lastX, lastY);
        updateStatus();
    }

    private void restoreFrom(HistoryEntry he) {
        board.copyFrom(he.snap);
        turn = he.turn;
        capturedB = he.capB;
        capturedW = he.capW;
        lastX = he.lastX;
        lastY = he.lastY;
    }

    private void doHint() {
        if (thinking || gameOver || !isHumanTurn()) return;
        thinking = true;
        updateStatus();
        final int token = ++searchToken;
        final int side = turn;
        final Board snapshot = board.clone();
        Thread t = new Thread(() -> {
            if (sharedEngine == null) sharedEngine = new Engine();
            int mv = sharedEngine.search(4, side, snapshot);
            ui.post(() -> {
                if (token != searchToken) { thinking = false; return; }
                thinking = false;
                if (mv >= 0 && mv != Engine.PASS) {
                    int x = mv & 0xFF, y = (mv >> 8) & 0xFF;
                    boardView.showHint(x, y, side); // 棋盘上闪烁残影显示建议位置
                    Toast.makeText(this,
                            "提示：" + colorName(side) + " 建议落子 (" + (x + 1) + ", " + (y + 1) + ")",
                            Toast.LENGTH_LONG).show();
                } else {
                    boardView.clearHint();
                    Toast.makeText(this, "当前无合适着法，可考虑虚手", Toast.LENGTH_SHORT).show();
                }
                updateStatus();
            });
        });
        t.start();
    }

    // ---------------- 棋谱 SGF ----------------

    private String buildSgf() {
        StringBuilder sb = new StringBuilder();
        sb.append("(\n");
        sb.append(";GM[1]FF[4]CA[UTF-8]SZ[").append(board.size).append("]KM[").append(Board.KOMI).append("]\n");
        for (HistoryEntry he : history) {
            if (he.passed) {
                sb.append(he.color == Board.BLACK ? ";B[]" : ";W[]");
            } else {
                sb.append(he.color == Board.BLACK ? ";B[" : ";W[");
                sb.append((char) ('a' + he.x)).append((char) ('a' + he.y));
                sb.append("]");
            }
        }
        if (gameOver) {
            double[] sc = board.score();
            String re = sc[0] > sc[1] ? "B+" + fmt(Math.abs(sc[0] - sc[1]))
                    : (sc[1] > sc[0] ? "W+" + fmt(Math.abs(sc[0] - sc[1])) : "0");
            sb.append("RE[").append(re).append("]");
        }
        sb.append(")\n");
        return sb.toString();
    }

    private int readSgfSize(String s) {
        Matcher m = Pattern.compile("SZ\\[(\\d{1,2})\\]").matcher(s);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
        }
        return 19;
    }

    /** 解析 SGF 主变化线（首个分支），返回着法序列；坐标支持 a-s 与小写。 */
    private ArrayList<SgfMove> parseSgfMain(String s) {
        SgfParser p = new SgfParser(s);
        p.parseGame();
        return p.moves;
    }

    private void importSgf(String text) {
        if (text == null || text.trim().isEmpty()) {
            Toast.makeText(this, "请先粘贴 SGF 棋谱", Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<SgfMove> moves = parseSgfMain(text);
        if (moves.isEmpty()) {
            Toast.makeText(this, "未解析到有效着法（仅支持单主线的 SGF）", Toast.LENGTH_LONG).show();
            return;
        }
        int sz = readSgfSize(text);
        // 导入的是完整棋谱，不应附加实战练习让子；临时关闭后恢复
        int savedH = prefs.handicap;
        prefs.handicap = 0;
        newGame(mode, aiLevel, humanSide, sz, false);
        prefs.handicap = savedH;
        for (SgfMove m : moves) {
            if (m.pass) applyPassRaw(m.color);
            else playRaw(m.x, m.y, m.color);
        }
        gameOver = false;
        boardView.setBoard(board);
        boardView.setLastMove(lastX, lastY);
        boardView.setInteractive(!gameOver && isHumanTurn());
        updateStatus();
        Toast.makeText(this, "已导入 " + moves.size() + " 手", Toast.LENGTH_SHORT).show();
        if (mode == MODE_AI && turn != humanSide) startAiTurn();
    }

    private void playRaw(int x, int y, int color) {
        pushHistory(x, y, color, false);
        ArrayList<Integer> caps = new ArrayList<>();
        int cap = board.play(x, y, color, caps);
        if (cap < 0) { history.remove(history.size() - 1); return; }
        if (color == Board.BLACK) capturedB += cap; else capturedW += cap;
        turn = Board.opposite(color);
        lastX = x; lastY = y;
    }

    private void applyPassRaw(int who) {
        pushHistory(-1, -1, who, true);
        board.passes++;
        turn = Board.opposite(who);
        lastX = lastY = -1;
    }

    private void showSgfDialog() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(12));

        TextView tg = new TextView(this);
        tg.setText("当前棋谱（SGF）");
        tg.setTextSize(13);
        tg.setTextColor(0xFFB49B77);
        box.addView(tg);

        TextView sgfView = new TextView(this);
        sgfView.setText(buildSgf());
        sgfView.setTextSize(11);
        sgfView.setTypeface(Typeface.MONOSPACE);
        sgfView.setTextColor(0xFFE8D8B8);
        sgfView.setBackgroundColor(0xFF241710);
        sgfView.setPadding(dp(8), dp(8), dp(8), dp(8));
        LinearLayout.LayoutParams sgfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(120));
        sgfLp.setMargins(0, dp(6), 0, dp(10));
        box.addView(sgfView, sgfLp);

        Button copy = makeBarButton("复制棋谱");
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Weiqi SGF", buildSgf()));
                Toast.makeText(this, "SGF 已复制到剪贴板", Toast.LENGTH_SHORT).show();
            }
        });
        box.addView(copy, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView ti = new TextView(this);
        ti.setText("粘贴 SGF 后点「导入棋谱」（将覆盖当前对局）");
        ti.setTextSize(13);
        ti.setTextColor(0xFFB49B77);
        ti.setPadding(0, dp(12), 0, dp(4));
        box.addView(ti);

        EditText et = new EditText(this);
        et.setHint("在此粘贴 SGF 文本");
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setMinLines(3);
        et.setMaxLines(6);
        et.setGravity(Gravity.TOP);
        et.setBackgroundColor(0xFF241710);
        et.setTextColor(0xFFE8D8B8);
        box.addView(et, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button imp = makeBarButton("导入棋谱");
        imp.setOnClickListener(v -> {
            String s = et.getText().toString();
            if (s.trim().isEmpty()) {
                Toast.makeText(this, "请先粘贴 SGF", Toast.LENGTH_SHORT).show();
                return;
            }
            if (optionsDlg != null) optionsDlg.dismiss();
            importSgf(s);
        });
        LinearLayout.LayoutParams impLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        impLp.setMargins(0, dp(10), 0, 0);
        box.addView(imp, impLp);

        sv.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("棋谱 SGF")
                .setView(sv)
                .setNegativeButton("关闭", null)
                .create();
        optionsDlg = dlg;
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (int) (getResources().getDisplayMetrics().heightPixels * 0.85));
        }
    }

    private void confirmExit() {
        new AlertDialog.Builder(this)
                .setTitle("退出对局？")
                .setMessage("当前对局进度会丢失。")
                .setPositiveButton("退出", (d, w) -> showMainMenu())
                .setNegativeButton("继续下棋", null)
                .show();
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    private void showMoveBanner(String text) {
        bannerToken++;
        final int my = bannerToken;
        statusView.setText(text);
        statusView.setTextColor(0xFFF0DCB0);
        ui.postDelayed(() -> {
            if (my == bannerToken) updateStatus();
        }, 1300);
    }

    // ---------------- 偏好 ----------------

    static class SgfMove {
        int color;
        int x, y;
        boolean pass;
    }

    /** 轻量 SGF 解析器：提取主变化线（遇变体只取第一个分支）。 */
    static class SgfParser {
        final String s;
        final int n;
        int i = 0;
        final ArrayList<SgfMove> moves = new ArrayList<>();

        SgfParser(String s) { this.s = s; this.n = s.length(); }

        void skipWs() { while (i < n && Character.isWhitespace(s.charAt(i))) i++; }

        void findStart() {
            skipWs();
            while (i < n && s.charAt(i) != '(' && s.charAt(i) != ';') i++;
        }

        void parseGame() {
            findStart();
            if (i < n && s.charAt(i) == '(') parseVariation();
        }

        void parseVariation() {
            // 消费本变体的 '('
            if (i < n && s.charAt(i) == '(') i++;
            parseSequence();                 // 第一个分支纳入主线
            if (i < n && s.charAt(i) == ')') i++;  // 跳过该分支尾 '}'
            while (i < n && s.charAt(i) == '(') skipVariation(); // 跳过其余兄弟变体
            if (i < n && s.charAt(i) == ')') i++;  // 跳过外层 ')'
        }

        void parseSequence() {
            while (i < n) {
                char c = s.charAt(i);
                if (c == ';') { i++; parseNode(); }
                else if (c == '(') { parseVariation(); }
                else if (c == ')') { return; }
                else if (Character.isWhitespace(c)) { i++; }
                else i++;
            }
        }

        void parseNode() {
            // 解析属性，直到遇到 '(' ')' ';' 或结束
            while (i < n) {
                char c = s.charAt(i);
                if (c == '(' || c == ')' || c == ';') return;
                if (Character.isWhitespace(c)) { i++; continue; }
                // 读属性 ID（字母）
                StringBuilder id = new StringBuilder();
                while (i < n && Character.isLetter(s.charAt(i))) { id.append(s.charAt(i)); i++; }
                skipWs();
                if (i < n && s.charAt(i) == '[') {
                    int j = i + 1;
                    StringBuilder val = new StringBuilder();
                    while (j < n && s.charAt(j) != ']') {
                        if (s.charAt(j) == '\\' && j + 1 < n) j++;
                        val.append(s.charAt(j));
                        j++;
                    }
                    String v = val.toString();
                    String idu = id.toString().toUpperCase();
                    if (idu.equals("B") || idu.equals("W")) {
                        SgfMove m = new SgfMove();
                        m.color = idu.equals("B") ? Board.BLACK : Board.WHITE;
                        if (v.length() >= 2 && Character.isLetter(v.charAt(0)) && Character.isLetter(v.charAt(1))) {
                            char cx = v.charAt(0), cy = v.charAt(1);
                            m.x = Character.isUpperCase(cx) ? cx - 'A' : cx - 'a';
                            m.y = Character.isUpperCase(cy) ? cy - 'A' : cy - 'a';
                            m.pass = false;
                        } else {
                            m.pass = true;
                        }
                        moves.add(m);
                    }
                    i = j + 1; // 跳过 ']'
                } else {
                    return; // 异常格式，停止
                }
            }
        }

        void skipVariation() {
            if (i < n && s.charAt(i) == '(') {
                int depth = 0;
                while (i < n) {
                    char c = s.charAt(i);
                    if (c == '(') depth++;
                    else if (c == ')') { depth--; i++; if (depth == 0) return; }
                    i++;
                }
            }
        }
    }

    static class HistoryEntry {
        Board snap;
        int turn, capB, capW, lastX, lastY;
        boolean passed;
        int x, y, color;
    }

    static class Prefs {
        private final SharedPreferences sp;
        int level = 2;
        int side = Board.BLACK;
        boolean sound = true;
        boolean rotated = false;
        int moveSpeed = 1;
        int size = 19;
        int handicap = 0; // 实战练习：电脑让子数（0=关闭）

        Prefs(Context c) {
            sp = c.getSharedPreferences("pure_weiqi", Context.MODE_PRIVATE);
            level = sp.getInt("level", 2);
            side = sp.getInt("side", Board.BLACK);
            sound = sp.getBoolean("sound", true);
            rotated = sp.getBoolean("rotated", false);
            moveSpeed = sp.getInt("moveSpeed", 1);
            size = sp.getInt("size", 19);
            handicap = sp.getInt("handicap", 0);
        }

        void save() {
            sp.edit().putInt("level", level).putInt("side", side)
                    .putBoolean("sound", sound).putBoolean("rotated", rotated)
                    .putInt("moveSpeed", moveSpeed).putInt("size", size)
                    .putInt("handicap", handicap).apply();
        }
    }
}
