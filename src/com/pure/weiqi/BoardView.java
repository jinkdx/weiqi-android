package com.pure.weiqi;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Random;

/**
 * 围棋棋盘视图：木质棋盘 + 星位 + 立体黑/白棋子，落子淡入缩放动画，提子红圈闪烁。
 * 背景与棋盘面预渲染成位图缓存；专用贴图画笔 bp 避免 alpha 污染导致色彩闪变。
 */
public class BoardView extends View {

    public interface Listener {
        void onPlace(int x, int y);
        void onTap(int x, int y);
    }

    public Board board = new Board(19);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float left, top, cell, boardW, boardH;
    private boolean interactive = true;
    private Listener listener;

    private int lastX = -1, lastY = -1;
    private boolean flipped = false;
    private int moveSpeed = 1;

    // 配色（暖木色）
    private static final int BG_WOOD_A = 0xFF5A3A1C;
    private static final int BG_WOOD_B = 0xFF3E2710;
    private static final int FACE_A = 0xFFE9C892;
    private static final int FACE_B = 0xFFD9B274;
    private static final int COLOR_LINE = 0xFF5E3A1C;

    // 落子淡入动画
    private boolean animating = false;
    private int ax = -1, ay = -1, aColor = 0;
    private final ArrayList<Integer> aCaptured = new ArrayList<>();
    private long animStart = 0, animDur = 300;
    private Runnable animOnDone = null;

    // 提示：闪烁残影（落子建议的位置）
    private int hintX = -1, hintY = -1, hintColor = 0;
    private boolean hintActive = false;
    private long hintStart = 0;
    private static final long HINT_DUR = 4500; // 残影持续 4.5 秒后自动消失

    private Bitmap bgBitmap;
    private Bitmap boardBitmap;
    private final Bitmap[] stoneCache = new Bitmap[2]; // [0] 黑, [1] 白
    private int builtSize = -1;
    private String lastError = null;

    public BoardView(Context c) {
        super(c);
    }

    public void setListener(Listener l) { this.listener = l; }
    public void setInteractive(boolean b) { interactive = b; invalidate(); }
    public void setFlipped(boolean f) { flipped = f; invalidate(); }
    public void setMoveSpeed(int s) { moveSpeed = s; }
    private long animDurationMs() { return moveSpeed == 0 ? 520 : (moveSpeed == 2 ? 170 : 300); }

    public void setBoard(Board b) {
        this.board = b;
        lastX = lastY = -1;
        animating = false;
        animOnDone = null;
        // 路数变化时必须先重算布局（cell 间距随 size 改变），再重建纹理，
        // 否则会沿用旧尺寸绘制，导致 9/13 路棋盘缩在角落、不自适应。
        if (getWidth() > 0 && getHeight() > 0) {
            layoutBoard();
            buildTextures();
        }
        invalidate();
    }

    public void setLastMove(int x, int y) {
        lastX = x; lastY = y;
        invalidate();
    }

    /** 在 (x,y) 显示一个随时间呼吸闪烁的建议残影（提示功能用）。 */
    public void showHint(int x, int y, int color) {
        hintX = x; hintY = y; hintColor = color;
        hintStart = System.currentTimeMillis();
        hintActive = true;
        interactive = true;
        invalidate();
    }

    /** 清除提示残影（落子或切换时调用）。 */
    public void clearHint() {
        if (hintActive) {
            hintActive = false;
            invalidate();
        }
    }

    public void animatePlace(int x, int y, int color, ArrayList<Integer> captured, Runnable onDone) {
        ax = x; ay = y; aColor = color;
        aCaptured.clear();
        if (captured != null) aCaptured.addAll(captured);
        animStart = System.currentTimeMillis();
        animDur = animDurationMs();
        animOnDone = onDone;
        animating = true;
        interactive = false;
        invalidate();
    }

    // 显示坐标（考虑翻转）
    private float sx(int x) { return left + (flipped ? (board.size - 1 - x) : x) * cell; }
    private float sy(int y) { return top + (flipped ? (board.size - 1 - y) : y) * cell; }

    private int[] nearest(float px, float py) {
        float fx = (px - left) / cell;
        float fy = (py - top) / cell;
        int bx = Math.round(fx), by = Math.round(fy);
        if (bx < 0 || bx > board.size - 1 || by < 0 || by > board.size - 1) return null;
        if (flipped) { bx = board.size - 1 - bx; by = board.size - 1 - by; }
        float dx = px - sx(bx), dy = py - sy(by);
        if (Math.hypot(dx, dy) > cell * 0.55f) return null;
        return new int[]{bx, by};
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        layoutBoard();
        buildTextures();
    }

    private void layoutBoard() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float margin = Math.min(w, h) * 0.045f;
        float avail = Math.min(w, h) - margin * 2;
        cell = avail / (board.size - 1);
        boardW = cell * (board.size - 1);
        boardH = cell * (board.size - 1);
        left = (w - boardW) / 2f;
        top = (h - boardH) / 2f;
    }

    private RectF boardFace() {
        float pad = cell * 0.62f;
        return new RectF(left - pad, top - pad, left + boardW + pad, top + boardH + pad);
    }

    private void buildTextures() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || cell <= 0) return;
        bgBitmap = makeBgWood(w, h);
        boardBitmap = makeBoardFace();
        buildStoneCache();
        builtSize = board.size;
    }

    private Bitmap makeBgWood(int w, int h) {
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(bm);
        Paint wp = new Paint(Paint.ANTI_ALIAS_FLAG);
        wp.setShader(new LinearGradient(0, 0, w, 0, BG_WOOD_A, BG_WOOD_B, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, wp);
        wp.setShader(null);
        Random rnd = new Random(20260501L);
        float plank = Math.max(24f, cell * 1.6f);
        for (float x = 0; x < w; x += plank) {
            wp.setColor(Color.argb(6 + rnd.nextInt(15), 20, 10, 2));
            c.drawRect(x, 0, Math.min(x + plank, w), h, wp);
            wp.setColor(Color.argb(80, 26, 13, 4));
            c.drawRect(x, 0, x + Math.max(1.2f, cell * 0.022f), h, wp);
        }
        wp.setStyle(Paint.Style.STROKE);
        wp.setStrokeWidth(1.2f);
        int lines = Math.max(40, (int) (w / 7));
        for (int i = 0; i < lines; i++) {
            float x = rnd.nextInt(Math.max(1, w));
            wp.setColor(Color.argb(9 + rnd.nextInt(15), 46, 26, 8));
            Path ph = new Path();
            ph.moveTo(x, -10);
            float xx = x;
            float step = Math.max(60f, h / 4f);
            for (float y = 0; y < h + step; y += step) {
                xx += (rnd.nextFloat() - 0.5f) * cell * 0.13f;
                ph.quadTo(xx + (rnd.nextFloat() - 0.5f) * 10, y + step / 2f, xx, y + step);
            }
            c.drawPath(ph, wp);
        }
        return bm;
    }

    private Bitmap makeBoardFace() {
        int w = getWidth(), h = getHeight();
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        RectF face = boardFace();

        Paint wp = new Paint(Paint.ANTI_ALIAS_FLAG);
        wp.setShader(new LinearGradient(face.left, face.top, face.right, face.bottom, FACE_A, FACE_B, Shader.TileMode.CLAMP));
        wp.setShadowLayer(cell * 0.12f, 0, cell * 0.07f, 0x66000000);
        c.drawRoundRect(face, cell * 0.22f, cell * 0.22f, wp);
        wp.clearShadowLayer();
        wp.setShader(null);

        // 面内木纹
        c.save();
        Path clip = new Path();
        clip.addRoundRect(face, cell * 0.22f, cell * 0.22f, Path.Direction.CW);
        c.clipPath(clip);
        Random rnd = new Random(7777L);
        Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
        gp.setStyle(Paint.Style.STROKE);
        gp.setStrokeWidth(1.3f);
        int lines = Math.max(30, (int) (face.height() / (cell * 0.16f)));
        for (int i = 0; i < lines; i++) {
            float y = face.top + rnd.nextFloat() * face.height();
            gp.setColor(Color.argb(7 + rnd.nextInt(12), 128, 88, 44));
            Path ph = new Path();
            ph.moveTo(face.left - 6, y);
            float yy = y;
            float step = Math.max(70f, face.width() / 4f);
            for (float x = face.left; x < face.right + step; x += step) {
                yy += (rnd.nextFloat() - 0.5f) * 7;
                ph.quadTo(x + step / 2f, yy + (rnd.nextFloat() - 0.5f) * 9, x + step, yy);
            }
            c.drawPath(ph, gp);
        }
        c.restore();

        // 网格
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(COLOR_LINE);
        p.setStrokeWidth(Math.max(1.5f, cell * 0.028f));
        int n = board.size;
        for (int i = 0; i < n; i++) {
            c.drawLine(left + i * cell, top, left + i * cell, top + boardH, p);
            c.drawLine(left, top + i * cell, left + boardW, top + i * cell, p);
        }
        // 外框加粗
        p.setStrokeWidth(Math.max(2.5f, cell * 0.05f));
        c.drawRect(left, top, left + boardW, top + boardH, p);

        drawStarPoints(c);
        return bm;
    }

    private void drawStarPoints(Canvas g) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(COLOR_LINE);
        int n = board.size;
        int[][] stars;
        if (n >= 19) {
            stars = new int[][]{{3,3},{3,9},{3,15},{9,3},{9,9},{9,15},{15,3},{15,9},{15,15}};
        } else if (n >= 13) {
            stars = new int[][]{{3,3},{3,9},{9,3},{9,9},{6,6}};
        } else {
            stars = new int[][]{{2,2},{2,6},{6,2},{6,6},{4,4}};
        }
        float r = Math.max(2.5f, cell * 0.09f);
        for (int[] s : stars) {
            g.drawCircle(left + s[0] * cell, top + s[1] * cell, r, p);
        }
    }

    private void buildStoneCache() {
        float rad = cell * 0.46f;
        if (rad <= 1f) return;
        int size = Math.max(12, (int) (rad * 2f + rad * 0.5f + 2));
        stoneCache[0] = makeStoneBitmap(size, rad, true);
        stoneCache[1] = makeStoneBitmap(size, rad, false);
    }

    private Bitmap makeStoneBitmap(int size, float rad, boolean black) {
        Bitmap bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        float cx = size / 2f, cy = size / 2f;
        Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
        pp.setShadowLayer(rad * 0.12f, 0, rad * 0.08f, 0x60000000);
        pp.setColor(black ? 0xFF2B2B2B : 0xFFF2F2EE);
        c.drawCircle(cx, cy, rad, pp);
        pp.clearShadowLayer();

        pp.setShader(new RadialGradient(cx - rad * 0.35f, cy - rad * 0.4f, rad * 0.2f,
                black ? 0xFF6E6E6E : 0xFFFFFFFF, black ? 0xFF161616 : 0xFFD6D6CE, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, pp);
        pp.setShader(null);

        pp.setStyle(Paint.Style.STROKE);
        pp.setStrokeWidth(Math.max(1f, rad * 0.05f));
        pp.setColor(black ? 0xFF000000 : 0xFFBFBFB0);
        c.drawCircle(cx, cy, rad * 0.95f, pp);
        return bm;
    }

    @Override
    protected void onDraw(Canvas g) {
        super.onDraw(g);
        try {
            if (cell <= 0) layoutBoard();
            if (bgBitmap == null || boardBitmap == null || stoneCache[0] == null) buildTextures();
            if (bgBitmap != null) g.drawBitmap(bgBitmap, 0, 0, bp);
            if (boardBitmap != null) g.drawBitmap(boardBitmap, 0, 0, bp);
            drawStones(g);
            drawLastMarker(g);
            if (hintActive) drawHint(g);
            if (animating) driveAnim(g);
            lastError = null;
        } catch (Throwable t) {
            lastError = (t != null ? t.getClass().getSimpleName() + ": " + t.getMessage() : "err");
        }
        if (lastError != null) drawError(g);
    }

    private void drawStones(Canvas g) {
        p.setShader(null);
        p.clearShadowLayer();
        p.setAlpha(255);
        p.setStyle(Paint.Style.FILL);
        int n = board.size;
        float rad = cell * 0.46f;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int c = board.stones[board.idx(x, y)];
                if (c == Board.EMPTY) continue;
                if (animating && x == ax && y == ay) continue; // 落子单独画（带缩放）
                drawStone(g, x, y, c == Board.BLACK ? 0 : 1, rad, 1f, 1f);
            }
        }
    }

    private void drawStone(Canvas g, int x, int y, int kind, float rad, float scale, float alpha) {
        Bitmap bm = stoneCache[kind];
        if (bm == null) return;
        float cx = sx(x), cy = sy(y);
        int bw = (int) (bm.getWidth() * scale);
        int bh = (int) (bm.getHeight() * scale);
        bp.setAlpha((int) (255 * alpha));
        g.drawBitmap(bm, null, new android.graphics.RectF(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f), bp);
        bp.setAlpha(255);
    }

    private void drawLastMarker(Canvas g) {
        if (lastX < 0 || lastY < 0) return;
        if (animating && lastX == ax && lastY == ay) return;
        int c = board.stones[board.idx(lastX, lastY)];
        if (c == Board.EMPTY) return;
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(Math.max(2f, cell * 0.05f));
        ringPaint.setColor(c == Board.BLACK ? 0xFFFFE08A : 0xFF3A2A12);
        g.drawCircle(sx(lastX), sy(lastY), cell * 0.20f, ringPaint);
    }

    private void driveAnim(Canvas g) {
        float prog = Math.min(1f, (System.currentTimeMillis() - animStart) / (float) animDur);
        float e = prog * prog * (3f - 2f * prog);       // smoothstep
        float scale = 0.5f + 0.5f * e;
        float alpha = prog;

        // 被提子：动画期间保留并闪红圈，落地才消失
        for (int idx : aCaptured) {
            int cx = idx % board.size, cy = idx / board.size;
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(cell * 0.07f);
            ringPaint.setColor(Color.argb((int) (220 * (1 - prog)), 0xE5, 0x30, 0x20));
            g.drawCircle(sx(cx), sy(cy), cell * (0.18f + 0.30f * prog), ringPaint);
        }

        drawStone(g, ax, ay, aColor == Board.BLACK ? 0 : 1, cell * 0.46f, scale, alpha);

        if (prog >= 1f) {
            animating = false;
            Runnable r = animOnDone; animOnDone = null;
            invalidate();
            if (r != null) r.run();
        } else {
            postInvalidateDelayed(16);
        }
    }

    private void drawHint(Canvas g) {
        long dt = System.currentTimeMillis() - hintStart;
        if (dt >= HINT_DUR) { hintActive = false; invalidate(); return; }
        float phase = (float) ((System.currentTimeMillis() % 1000) / 1000.0);
        float pulse = 0.5f - 0.5f * (float) Math.cos(phase * Math.PI * 2); // 0..1..0 呼吸
        float cx = sx(hintX), cy = sy(hintY);
        int kind = (hintColor == Board.BLACK) ? 0 : 1;
        Bitmap bm = stoneCache[kind];
        if (bm != null) {
            int bw = bm.getWidth(), bh = bm.getHeight();
            bp.setAlpha((int) (255 * (0.30f + 0.45f * pulse)));
            g.drawBitmap(bm, null, new RectF(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f), bp);
            bp.setAlpha(255);
        }
        // 呼吸外圈
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(cell * 0.06f);
        ringPaint.setColor(Color.argb((int) (200 * pulse), 0xFF, 0xE0, 0x70));
        g.drawCircle(cx, cy, cell * (0.58f + 0.10f * pulse), ringPaint);
        // 中心亮点
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (210 * pulse), 0xFF, 0xF2, 0xC0));
        g.drawCircle(cx, cy, cell * 0.10f, p);
        postInvalidateDelayed(33);
    }

    private void drawError(Canvas g) {
        Paint e = new Paint(Paint.ANTI_ALIAS_FLAG);
        e.setColor(0xFFB00020);
        e.setStyle(Paint.Style.FILL);
        g.drawRect(0, 0, getWidth(), getHeight(), e);
        e.setColor(0xFFFFFFFF);
        e.setTextSize(Math.max(11f, getWidth() / 46f));
        e.setTypeface(android.graphics.Typeface.MONOSPACE);
        e.setTextAlign(Paint.Align.LEFT);
        g.drawText("棋盘渲染错误: " + lastError, 12, getHeight() * 0.5f, e);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        try {
            if (!interactive) return true;
            if (e.getAction() != MotionEvent.ACTION_DOWN) return true;
            int[] hit = nearest(e.getX(), e.getY());
            if (hit == null) return true;
            int x = hit[0], y = hit[1];
            int i = board.idx(x, y);
            if (board.stones[i] != Board.EMPTY) {
                if (listener != null) listener.onTap(x, y);
                return true;
            }
            if (i == board.koPoint) {
                if (listener != null) listener.onTap(x, y);
                return true;
            }
            if (listener != null) listener.onPlace(x, y);
            return true;
        } catch (Throwable t) {
            lastError = (t != null ? t.getClass().getSimpleName() : "err");
            invalidate();
            return true;
        }
    }
}
