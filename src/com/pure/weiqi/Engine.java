package com.pure.weiqi;

import java.util.ArrayList;
import java.util.Random;

/**
 * 轻量围棋 AI：规则引擎 + 启发式评估，按难度分级。
 * 不做完整搜索（KataGo 等体量过大），用 1 层贪心 + 高级档有限 2 层，
 * 配合吃子优先、避免自紧气、避免填自己的眼等策略，得到可玩的对手。
 */
public final class Engine {

    private final Random rnd = new Random();

    /** 走法编码 x | (y<<8)；无合法着法时返回 PASS(-2)，由上层执行虚手 */
    public static final int PASS = -2;

    public int search(int level, int color, Board b) {
        ArrayList<int[]> moves = legalMoves(b, color);
        if (moves.isEmpty()) return PASS;

        if (level <= 1) {
            // 入门：随机合法着法（避开填自己的眼与明显自紧气）
            ArrayList<int[]> pool = new ArrayList<>();
            for (int[] m : moves) {
                if (b.isEye(m[0], m[1], color)) continue;
                if (selfAtariAfter(b, m[0], m[1], color)) continue;
                pool.add(m);
            }
            if (pool.isEmpty()) pool = moves;
            int[] pick = pool.get(rnd.nextInt(pool.size()));
            return pick[0] | (pick[1] << 8);
        }

        // 对所有候选做 1 层评估
        double[] scores = new double[moves.size()];
        double best = -1e18;
        for (int k = 0; k < moves.size(); k++) {
            scores[k] = evalMove(b, moves.get(k)[0], moves.get(k)[1], color, level);
            if (scores[k] > best) best = scores[k];
        }

        // 难度越高，候选收敛越紧
        double band = level <= 2 ? 6.0 : (level <= 3 ? 2.0 : 0.3);
        ArrayList<int[]> choice = new ArrayList<>();
        for (int k = 0; k < moves.size(); k++) {
            if (scores[k] >= best - band) choice.add(moves.get(k));
        }
        if (choice.isEmpty()) choice = moves;

        // 高级/大师：对收窄后的候选做有限 2 层（看对方能否立即吃回）
        if (level >= 4 && choice.size() > 1) {
            int cap = Math.min(choice.size(), 14); // 控制 2 层开销
            double best2 = -1e18;
            for (int i = 0; i < cap; i++) {
                double s2 = evalMove2(b, choice.get(i)[0], choice.get(i)[1], color, level);
                if (s2 > best2) best2 = s2;
            }
            ArrayList<int[]> top2 = new ArrayList<>();
            for (int i = 0; i < cap; i++) {
                if (evalMove2(b, choice.get(i)[0], choice.get(i)[1], color, level) >= best2 - 0.4) {
                    top2.add(choice.get(i));
                }
            }
            if (!top2.isEmpty()) choice = top2;
        }

        int[] pick = choice.get(rnd.nextInt(choice.size()));
        return pick[0] | (pick[1] << 8);
    }

    /** 生成全部合法着法（不修改传入棋盘） */
    public ArrayList<int[]> legalMoves(Board b, int color) {
        ArrayList<int[]> out = new ArrayList<>();
        for (int y = 0; y < b.size; y++) {
            for (int x = 0; x < b.size; x++) {
                if (b.stones[b.idx(x, y)] != Board.EMPTY) continue;
                if (isLegal(b, x, y, color)) out.add(new int[]{x, y});
            }
        }
        return out;
    }

    private boolean isLegal(Board b, int x, int y, int color) {
        int i = b.idx(x, y);
        if (b.stones[i] != Board.EMPTY) return false;
        if (i == b.koPoint) return false;
        int opp = Board.opposite(color);
        boolean capture = false;
        for (int[] d : DIRS) {
            int nx = x + d[0], ny = y + d[1];
            if (!b.onBoard(nx, ny)) continue;
            if (b.stones[b.idx(nx, ny)] == opp && b.groupLiberties(nx, ny) == 0) capture = true;
        }
        if (capture) return true;
        Board c = b.clone();
        c.stones[i] = color;
        return c.groupLiberties(x, y) > 0;
    }

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private double evalMove(Board b, int x, int y, int color, int level) {
        Board c = b.clone();
        ArrayList<Integer> caps = new ArrayList<>();
        int cap = c.play(x, y, color, caps);
        if (cap < 0) return -1e18;
        boolean captured = cap > 0;
        double s = cap * (8.0 + level * 1.5);          // 吃子越多越好

        int myLib = libertiesOf(c, x, y);
        if (!captured) {
            if (myLib <= 1) s -= 40;                   // 自紧气（送吃）
            else if (myLib == 2) s -= 6;
        }

        s += countAtari(c, color) * (3.0 + level * 0.6); // 制造对方紧气（威胁）

        s += contactBonus(c, x, y, color) * 1.2;         // 靠近已有棋子（接触/扩展）
        if (x == 0 || y == 0 || x == b.size - 1 || y == b.size - 1) s -= 2.5; // 少走第一线
        double cx = (b.size - 1) / 2.0, cy = (b.size - 1) / 2.0;
        double dist = Math.abs(x - cx) + Math.abs(y - cy);
        s += (b.size - dist) * 0.05;                    // 轻微中心偏好

        if (!captured && b.isEye(x, y, color)) s -= 100; // 不要填自己的眼
        return s;
    }

    private double evalMove2(Board b, int x, int y, int color, int level) {
        double base = evalMove(b, x, y, color, level);
        Board c = b.clone();
        c.play(x, y, color, null);
        int opp = Board.opposite(color);
        int target = b.idx(x, y);
        int cap = 12; // 限制对方应手候选数
        java.util.List<int[]> oppMoves = legalMoves(c, opp);
        if (oppMoves.size() > cap) oppMoves = oppMoves.subList(0, cap);
        for (int[] m : oppMoves) {
            Board t = c.clone();
            ArrayList<Integer> oc = new ArrayList<>();
            int r = t.play(m[0], m[1], opp, oc);
            if (r > 0 && oc.contains(target)) { base -= 12; break; } // 对方能立刻吃回刚落的子
        }
        return base;
    }

    private boolean selfAtariAfter(Board b, int x, int y, int color) {
        Board c = b.clone();
        int r = c.play(x, y, color, null);
        if (r < 0) return true;
        if (r > 0) return false;
        return libertiesOf(c, x, y) <= 1;
    }

    private int libertiesOf(Board b, int x, int y) {
        int color = b.stones[b.idx(x, y)];
        if (color == Board.EMPTY) return 0;
        boolean[] seen = new boolean[b.stones.length];
        int[] st = new int[b.stones.length];
        int sp = 0;
        st[sp++] = b.idx(x, y);
        seen[b.idx(x, y)] = true;
        int lib = 0;
        while (sp > 0) {
            int cur = st[--sp];
            int cx = cur % b.size, cy = cur / b.size;
            for (int[] d : DIRS) {
                int nx = cx + d[0], ny = cy + d[1];
                if (!b.onBoard(nx, ny)) continue;
                int ni = b.idx(nx, ny);
                if (b.stones[ni] == Board.EMPTY) {
                    if (!seen[ni]) { seen[ni] = true; lib++; }
                } else if (b.stones[ni] == color && !seen[ni]) {
                    seen[ni] = true;
                    st[sp++] = ni;
                }
            }
        }
        return lib;
    }

    private int countAtari(Board b, int color) {
        int opp = Board.opposite(color);
        boolean[] checked = new boolean[b.stones.length];
        int cnt = 0;
        for (int i = 0; i < b.stones.length; i++) {
            if (b.stones[i] == opp && !checked[i]) {
                if (groupLib(b, i, checked) == 1) cnt++;
            }
        }
        return cnt;
    }

    private int groupLib(Board b, int start, boolean[] checked) {
        int color = b.stones[start];
        int[] st = new int[b.stones.length];
        boolean[] gseen = new boolean[b.stones.length];
        boolean[] lseen = new boolean[b.stones.length];
        int sp = 0;
        st[sp++] = start;
        gseen[start] = true;
        int lib = 0;
        while (sp > 0) {
            int cur = st[--sp];
            int cx = cur % b.size, cy = cur / b.size;
            for (int[] d : DIRS) {
                int nx = cx + d[0], ny = cy + d[1];
                if (!b.onBoard(nx, ny)) continue;
                int ni = b.idx(nx, ny);
                if (b.stones[ni] == Board.EMPTY) {
                    if (!lseen[ni]) { lseen[ni] = true; lib++; }
                } else if (b.stones[ni] == color && !gseen[ni]) {
                    gseen[ni] = true;
                    st[sp++] = ni;
                }
            }
        }
        for (int i = 0; i < b.stones.length; i++) if (gseen[i]) checked[i] = true;
        return lib;
    }

    private int contactBonus(Board b, int x, int y, int color) {
        int n = 0;
        int[][] D = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (int[] d : D) {
            int nx = x + d[0], ny = y + d[1];
            if (!b.onBoard(nx, ny)) continue;
            if (b.stones[b.idx(nx, ny)] != Board.EMPTY) n++;
        }
        return n;
    }
}
