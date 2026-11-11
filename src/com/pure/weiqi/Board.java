package com.pure.weiqi;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * 围棋规则内核（19/13/9 路通用）。
 * 棋子落在交叉点，index = y * size + x。
 * 提供：落子与提子、打劫禁着、自杀判定、眼位判断、数子（area scoring + 贴目）、克隆与快照。
 */
public final class Board {

    public static final int EMPTY = 0;
    public static final int BLACK = 1;
    public static final int WHITE = 2;
    public static final double KOMI = 7.5;

    public int size;
    public int[] stones;
    public int koPoint;   // 下一手禁止落子的交叉点 index；-1 表示无
    public int passes;    // 连续虚手数

    private int[] stack;
    private boolean[] groupSeen;
    private boolean[] libSeen;

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    public Board() { setSize(19); }
    public Board(int n) { setSize(n); }

    public void setSize(int n) {
        size = n;
        stones = new int[n * n];
        stack = new int[n * n];
        groupSeen = new boolean[n * n];
        libSeen = new boolean[n * n];
        koPoint = -1;
        passes = 0;
    }

    public void clear() {
        Arrays.fill(stones, EMPTY);
        koPoint = -1;
        passes = 0;
    }

    public void copyFrom(Board o) {
        if (o.size != size) setSize(o.size);
        System.arraycopy(o.stones, 0, stones, 0, stones.length);
        koPoint = o.koPoint;
        passes = o.passes;
    }

    public int idx(int x, int y) { return y * size + x; }
    public boolean onBoard(int x, int y) { return x >= 0 && x < size && y >= 0 && y < size; }
    public int colorAt(int x, int y) { return stones[idx(x, y)]; }
    public static int opposite(int c) { return c == BLACK ? WHITE : BLACK; }

    /** 计算 (x,y) 所在棋块的气数（groupSeen 标记该块、libSeen 标记已数空点，均内部重置） */
    private int groupInfo(int x, int y) {
        int color = stones[idx(x, y)];
        if (color == EMPTY) return 0;
        Arrays.fill(groupSeen, false);
        Arrays.fill(libSeen, false);
        int sp = 0;
        stack[sp++] = idx(x, y);
        groupSeen[idx(x, y)] = true;
        int lib = 0;
        while (sp > 0) {
            int cur = stack[--sp];
            int cx = cur % size, cy = cur / size;
            for (int[] d : DIRS) {
                int nx = cx + d[0], ny = cy + d[1];
                if (!onBoard(nx, ny)) continue;
                int ni = idx(nx, ny);
                if (stones[ni] == EMPTY) {
                    if (!libSeen[ni]) { libSeen[ni] = true; lib++; }
                } else if (stones[ni] == color && !groupSeen[ni]) {
                    groupSeen[ni] = true;
                    stack[sp++] = ni;
                }
            }
        }
        return lib;
    }

    /** 暴露给外部读取某点棋块的气数 */
    public int groupLiberties(int x, int y) { return groupInfo(x, y); }

    private int removeMarkedGroup() {
        int n = 0;
        for (int i = 0; i < stones.length; i++) {
            if (groupSeen[i]) { stones[i] = EMPTY; n++; }
        }
        return n;
    }

    /**
     * 在 (x,y) 落 color 子。返回提掉对方棋子数；非法（已有子 / 打劫禁着 / 自杀）返回 -1。
     * capturedOut 非空时填入被提子的 index 列表。
     */
    public int play(int x, int y, int color, ArrayList<Integer> capturedOut) {
        if (!onBoard(x, y)) return -1;
        int i = idx(x, y);
        if (stones[i] != EMPTY) return -1;
        if (i == koPoint) return -1;

        stones[i] = color;
        int opp = opposite(color);
        int captured = 0;
        if (capturedOut != null) capturedOut.clear();

        for (int[] d : DIRS) {
            int nx = x + d[0], ny = y + d[1];
            if (!onBoard(nx, ny)) continue;
            int ni = idx(nx, ny);
            if (stones[ni] == opp) {
                int lib = groupInfo(nx, ny);
                if (lib == 0) {
                    if (capturedOut != null) {
                        for (int k = 0; k < stones.length; k++) if (groupSeen[k]) capturedOut.add(k);
                    }
                    captured += removeMarkedGroup();
                }
            }
        }

        // 自杀判定：未提子且自身无气 -> 非法
        if (captured == 0) {
            int myLib = groupInfo(x, y);
            if (myLib == 0) {
                stones[i] = EMPTY;
                return -1;
            }
        }

        // 打劫：仅当提一子、且落子棋块为单子且只剩一气时，禁止对方立即回提。
        // 该唯一气点正是被提子的位置，无需依赖 capturedOut 参数。
        koPoint = -1;
        if (captured == 1) {
            int myLib = groupInfo(x, y);
            int mySize = 0;
            for (int k = 0; k < stones.length; k++) if (groupSeen[k]) mySize++;
            if (myLib == 1 && mySize == 1) {
                for (int[] d : DIRS) {
                    int nx = x + d[0], ny = y + d[1];
                    if (onBoard(nx, ny) && stones[idx(nx, ny)] == EMPTY) {
                        koPoint = idx(nx, ny);
                        break;
                    }
                }
            }
        }
        return captured;
    }

    /** 该空点是否为 color 的眼（用于 AI 避免自填眼） */
    public boolean isEye(int x, int y, int color) {
        if (stones[idx(x, y)] != EMPTY) return false;
        for (int[] d : DIRS) {
            int nx = x + d[0], ny = y + d[1];
            if (!onBoard(nx, ny)) continue;
            if (stones[idx(nx, ny)] != color) return false;
        }
        int oppDiag = 0, diagOnBoard = 0;
        int[][] D = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (int[] d : D) {
            int nx = x + d[0], ny = y + d[1];
            if (!onBoard(nx, ny)) continue;
            diagOnBoard++;
            if (stones[idx(nx, ny)] == opposite(color)) oppDiag++;
        }
        if (diagOnBoard == 4) return oppDiag == 0;   // 中心眼
        if (diagOnBoard == 2) return oppDiag == 0;   // 边眼
        return oppDiag <= 1;                         // 角眼
    }

    /** 深拷贝（AI 搜索与悔棋快照用） */
    public Board clone() {
        Board b = new Board();
        b.setSize(size);
        System.arraycopy(stones, 0, b.stones, 0, stones.length);
        b.koPoint = koPoint;
        b.passes = passes;
        return b;
    }

    /**
     * area 数子：盘上活子各计 1 目，单色包围的空点归该色；双色/无主空点为单官不计。
     * 白方加上贴目 KOMI。返回 {黑目, 白目}。
     */
    public double[] score() {
        double black = 0, white = 0;
        boolean[] seen = new boolean[stones.length];
        for (int i = 0; i < stones.length; i++) {
            if (stones[i] == BLACK) black++;
            else if (stones[i] == WHITE) white++;
            else seen[i] = true; // 空点稍后 flood
        }
        for (int start = 0; start < stones.length; start++) {
            if (stones[start] != EMPTY || !seen[start]) continue;
            ArrayList<Integer> region = new ArrayList<>();
            int sp = 0;
            stack[sp++] = start;
            seen[start] = false;
            boolean touchB = false, touchW = false;
            while (sp > 0) {
                int cur = stack[--sp];
                region.add(cur);
                int cx = cur % size, cy = cur / size;
                for (int[] d : DIRS) {
                    int nx = cx + d[0], ny = cy + d[1];
                    if (!onBoard(nx, ny)) continue;
                    int ni = idx(nx, ny);
                    if (stones[ni] == EMPTY) {
                        if (seen[ni]) { seen[ni] = false; stack[sp++] = ni; }
                    } else if (stones[ni] == BLACK) touchB = true;
                    else if (stones[ni] == WHITE) touchW = true;
                }
            }
            if (touchB && !touchW) black += region.size();
            else if (touchW && !touchB) white += region.size();
        }
        white += KOMI;
        return new double[]{black, white};
    }
}
