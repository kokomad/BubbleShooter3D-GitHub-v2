package com.cards.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.media.SoundPool;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import java.util.*;

public class GameActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        setContentView(new GameView(this));
    }

    static class GameView extends View {
        static final float W = 941, H = 1672, R = 42, D = 85, ROW = 74, TOP = 210;
        static final int ROWS = 14, COLS = 11, RAINBOW = 6, BOMB = 7, BOLT = 8;
        final int[] colors = {0xffe3202c, 0xff1fae2f, 0xff1668e8, 0xfff0ad12, 0xff8a25d6, 0xff555555};
        final String[] icons = {"♠", "♦", "♥", "♣", "★", ""};
        final String[] powerNames = {"ألوان خاصة", "قنبلة", "صاعقة", "مؤثر سحري"};
        final int[] powerX = {110, 312, 624, 832}, uses = {3, 3, 3, 3};
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Random rnd = new Random();
        final int[][] grid = new int[ROWS][COLS];
        final SoundPool sp = new SoundPool.Builder().setMaxStreams(4).build();
        final int sPop, sShoot, sSwap, sCombo, sOver, sLevel;
        final Bitmap bg;
        final SharedPreferences prefs;
        int level = 1, score, best, cur, next, misses, state; // 0 play, 1 pause, 2 lost, 3 won
        float shake;
        int shots, stars, popsTotal;
        String toast = "";
        long toastEnd;
        final List<float[]> parts = new ArrayList<>(); // x,y,vx,vy,life,color
        float x, y, vx, vy, aimX = 470, aimY = 900, scale, ox, oy;
        boolean flying, aiming;
        long last;

        GameView(Context c) {
            super(c);
            bg = BitmapFactory.decodeResource(getResources(), com.cards.launcher.R.drawable.game_castle_bg);
            prefs = c.getSharedPreferences("royal_bubbles", 0);
            best = prefs.getInt("best", 0);
            level = prefs.getInt("level", 1);
            score = prefs.getInt("score", 0);
            popsTotal = prefs.getInt("pops", 0);
            sPop = sp.load(c, com.cards.launcher.R.raw.pop, 1); sShoot = sp.load(c, com.cards.launcher.R.raw.shoot, 1);
            sSwap = sp.load(c, com.cards.launcher.R.raw.swap, 1); sCombo = sp.load(c, com.cards.launcher.R.raw.combo, 1);
            sOver = sp.load(c, com.cards.launcher.R.raw.gameover, 1); sLevel = sp.load(c, com.cards.launcher.R.raw.level, 1);
            start();
        }

        void save() {
            SharedPreferences.Editor e = prefs.edit();
            e.putInt("level", level).putInt("score", score).putInt("best", best).putInt("pops", popsTotal);
            for (int i = 0; i < 4; i++) e.putInt("use" + i, uses[i]);
            e.apply();
        }

        int palette() { return Math.min(5, 3 + (level - 1) / 8); }

        void say(String t) { toast = t; toastEnd = System.currentTimeMillis() + 2500; }

        void award(String key, String title) {
            if (prefs.getBoolean(key, false)) return;
            prefs.edit().putBoolean(key, true).apply();
            uses[rnd.nextInt(4)]++;
            say("إنجاز: " + title + " (+1 سلاح)");
        }

        void play(int s) { sp.play(s, 1, 1, 1, 0, 1); }

        void start() {
            for (int[] row : grid) Arrays.fill(row, -1);
            for (int r = 0; r < Math.min(4 + level / 12, 8); r++)
                for (int c = 0; c < cols(r); c++)
                    grid[r][c] = c > 0 && rnd.nextInt(100) < Math.max(20, 65 - level / 2) ? grid[r][c - 1] : rnd.nextInt(palette());
            cur = pick(); next = pick();
            flying = false; misses = 0; state = 0;
            for (int i = 0; i < 4; i++) uses[i] = prefs.getInt("use" + i, 3);
            shots = 0; parts.clear();
        }

        int cols(int r) { return r % 2 == 0 ? COLS : COLS - 1; }
        float cx(int r, int c) { return 43 + c * D + (r % 2) * D / 2; }
        float cy(int r) { return TOP + r * ROW; }

        int pick() {
            List<Integer> l = new ArrayList<>();
            for (int[] row : grid) for (int v : row) if (v >= 0) l.add(v);
            return l.isEmpty() ? rnd.nextInt(palette()) : l.get(rnd.nextInt(l.size()));
        }

        List<int[]> near(int r, int c) {
            int s = r % 2 == 0 ? -1 : 0;
            int[][] n = {{r, c - 1}, {r, c + 1}, {r - 1, c + s}, {r - 1, c + s + 1}, {r + 1, c + s}, {r + 1, c + s + 1}};
            List<int[]> out = new ArrayList<>();
            for (int[] a : n)
                if (a[0] >= 0 && a[0] < ROWS && a[1] >= 0 && a[1] < cols(a[0])) out.add(a);
            return out;
        }

        // connected cells; color < 0 means any color
        List<int[]> flood(List<int[]> seeds, int color) {
            boolean[][] seen = new boolean[ROWS][COLS];
            List<int[]> out = new ArrayList<>();
            for (int[] s : seeds) { seen[s[0]][s[1]] = true; out.add(s); }
            for (int i = 0; i < out.size(); i++)
                for (int[] n : near(out.get(i)[0], out.get(i)[1])) {
                    int v = grid[n[0]][n[1]];
                    if (!seen[n[0]][n[1]] && v >= 0 && (color < 0 || v == color)) {
                        seen[n[0]][n[1]] = true; out.add(n);
                    }
                }
            return out;
        }

        int remove(List<int[]> cells) {
            int n = 0;
            for (int[] a : cells) if (grid[a[0]][a[1]] >= 0) {
                for (int i = 0; i < 8; i++)
                    parts.add(new float[]{cx(a[0], a[1]), cy(a[0]), rnd.nextInt(500) - 250, rnd.nextInt(500) - 350, 1, colors[Math.min(grid[a[0]][a[1]], 5)]});
                grid[a[0]][a[1]] = -1; n++; }
            popsTotal += n;
            if (n > 0) { shake = Math.min(22, 5 + n); performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); }
            score += n * 10 * (n > 5 ? 2 : 1);
            return n;
        }

        void land() {
            flying = false;
            int br = -1, bc = 0;
            float bd = Float.MAX_VALUE;
            for (int r = 0; r < ROWS; r++) for (int c = 0; c < cols(r); c++) {
                boolean attached = r == 0;
                for (int[] n : near(r, c)) attached |= grid[n[0]][n[1]] >= 0;
                float d = (float) Math.hypot(x - cx(r, c), y - cy(r));
                if (grid[r][c] < 0 && attached && d < bd) { bd = d; br = r; bc = c; }
            }
            if (br < 0) { end(2); return; }
            List<int[]> hit = new ArrayList<>();
            if (cur == BOMB) {
                for (int r = 0; r < ROWS; r++) for (int c = 0; c < cols(r); c++)
                    if (Math.hypot(cx(r, c) - cx(br, bc), cy(r) - cy(br)) < D * 2.1) hit.add(new int[]{r, c});
            } else if (cur == BOLT) {
                for (int c = 0; c < cols(br); c++) hit.add(new int[]{br, c});
            } else {
                if (cur == RAINBOW) {
                    int most = 0;
                    for (int[] n : near(br, bc)) {
                        int v = grid[n[0]][n[1]];
                        if (v < 0) continue;
                        int size = flood(Collections.singletonList(n), v).size();
                        if (size > most) { most = size; cur = v; }
                    }
                    if (cur == RAINBOW) cur = rnd.nextInt(palette());
                }
                grid[br][bc] = cur;
                List<int[]> group = flood(Collections.singletonList(new int[]{br, bc}), cur);
                if (group.size() >= 3) hit = group;
            }
            settle(remove(hit));
            cur = next; next = pick();
        }

        void settle(int popped) {
            if (popped > 0) {
                List<int[]> roof = new ArrayList<>();
                for (int c = 0; c < COLS; c++) if (grid[0][c] >= 0) roof.add(new int[]{0, c});
                boolean[][] held = new boolean[ROWS][COLS];
                for (int[] a : flood(roof, -1)) held[a[0]][a[1]] = true;
                List<int[]> loose = new ArrayList<>();
                for (int r = 0; r < ROWS; r++) for (int c = 0; c < COLS; c++)
                    if (!held[r][c]) loose.add(new int[]{r, c});
                popped += remove(loose);
                play(popped > 5 ? sCombo : sPop);
            } else if (++misses >= Math.max(4, 7 - level / 25)) {
                misses = 0;
                // shift by two rows so the hex offset stays correct
                for (int r = ROWS - 1; r >= 2; r--) grid[r] = grid[r - 2].clone();
                for (int r = 0; r < 2; r++) {
                    Arrays.fill(grid[r], -1);
                    for (int c = 0; c < cols(r); c++) grid[r][c] = rnd.nextInt(palette());
                }
            }
            if (score > best) { best = score; prefs.edit().putInt("best", best).apply(); }
            boolean empty = true, low = false;
            for (int r = 0; r < ROWS; r++) for (int v : grid[r]) if (v >= 0) { empty = false; low |= r >= 11; }
            if (popped >= 10) award("big", "انفجار ضخم");
            if (popsTotal >= 500) award("p500", "500 فقاعة");
            save();
            if (empty) end(3); else if (low) end(2);
        }

        void end(int s) {
            state = s;
            if (s == 3) {
                stars = shots <= 20 + level / 4 ? 3 : shots <= 35 + level / 4 ? 2 : 1;
                score += stars * 500;
                best = Math.max(best, score);
                prefs.edit().putInt("stars" + level, Math.max(stars, prefs.getInt("stars" + level, 0))).apply();
                uses[rnd.nextInt(4)]++;
                if (level % 10 == 0) award("lv" + level, "المستوى " + level);
                save();
                // store the next level now so progress survives closing the app
                prefs.edit().putInt("level", level + 1).apply();
            } play(s == 3 ? sLevel : sOver); }

        void box(Canvas c, float l, float t, float r, float b, int fill) {
            p.setStyle(Paint.Style.FILL); p.setColor(fill);
            c.drawRoundRect(l, t, r, b, 30, 30, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5); p.setColor(0xffe8b23a);
            c.drawRoundRect(l, t, r, b, 30, 30, p);
            p.setStyle(Paint.Style.FILL);
        }

        void text(Canvas c, String s, float tx, float ty, float size, int color) {
            p.setColor(color); p.setTextSize(size); p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText(s, tx, ty, p);
        }

        void ball(Canvas c, int v, float bx, float by, float r) {
            if (v == RAINBOW) {
                p.setShader(new SweepGradient(bx, by, new int[]{-65536, -256, 0xff00ff00, 0xff0000ff, -65536}, null));
            } else {
                int base = colors[Math.min(v, 5)];
                p.setShader(new RadialGradient(bx - r * .3f, by - r * .4f, r * 1.5f,
                        new int[]{0xffffffff, base, base}, new float[]{0, .4f, 1}, Shader.TileMode.CLAMP));
            }
            p.setColor(-1); c.drawCircle(bx, by, r, p); p.setShader(null);
            String icon = v == BOMB ? "☠" : v == BOLT ? "⚡" : v == RAINBOW ? "" : icons[v];
            text(c, icon, bx, by + r * .42f, r * 1.2f, -1);
        }

        @Override protected void onDraw(Canvas c) {
            long now = System.nanoTime();
            float dt = Math.min((now - last) / 1e9f, .03f);
            last = now;
            if (flying && state == 0) {
                for (int step = 0; step < 6 && flying; step++) {
                    x += vx * dt / 6; y += vy * dt / 6;
                    if (x < R || x > W - R) { vx = -vx; x = Math.max(R, Math.min(W - R, x)); }
                    boolean touch = y <= TOP;
                    for (int r = 0; r < ROWS; r++) for (int k = 0; k < cols(r); k++)
                        touch |= grid[r][k] >= 0 && Math.hypot(x - cx(r, k), y - cy(r)) < D * .88;
                    if (touch) land();
                }
            }
            scale = Math.min(getWidth() / W, getHeight() / H);
            ox = (getWidth() - W * scale) / 2; oy = (getHeight() - H * scale) / 2;
            c.drawColor(0xff0b1450);
            c.translate(ox, oy); c.scale(scale, scale);
            p.setShader(new LinearGradient(0, 0, 0, H, 0xff080d38, 0xff15277a, Shader.TileMode.CLAMP));
            p.setColor(-1); c.drawRect(0, 0, W, H, p); p.setShader(null);
            c.drawBitmap(bg, null, new RectF(0, 750, W, 1185), p);
            p.setShader(new LinearGradient(0, 1185, 0, H, 0xff17348f, 0xff0a1035, Shader.TileMode.CLAMP));
            c.drawRect(0, 1185, W, H, p); p.setShader(null);

            float t = (now / 1000000L % 100000L) / 1000f;
            int[] tint = {0x00000000, 0x22ff40a0, 0x2200ffb0, 0x22ff9000, 0x228040ff};
            p.setColor(tint[(level - 1) / 10 % 5]); c.drawRect(0, 750, W, H, p);
            for (int i = 0; i < 45; i++) {
                float sx = (i * 211) % W, sy = i < 30 ? 180 + (i * 97) % 650 : 1190 + (i * 53) % 280;
                p.setColor(Color.argb((int) (110 + 100 * Math.sin(t * 2 + i)), 255, 240, 180));
                c.drawCircle(sx + (float) Math.sin(t + i) * 8, sy, i % 3 + 2, p);
            }
            c.save();
            if (shake > .5f) { c.translate((rnd.nextFloat() - .5f) * shake, (rnd.nextFloat() - .5f) * shake); shake *= .88f; }

            box(c, 25, 28, 133, 136, 0xff1456d8);
            text(c, state == 1 ? "▶" : "II", 79, 101, 56, -1);
            String[] head = {"المستوى", "النقاط", "الأفضل"};
            int[] value = {level, score, best};
            float[][] h = {{140, 320}, {335, 610}, {625, 915}};
            for (int i = 0; i < 3; i++) {
                box(c, h[i][0], 25, h[i][1], 140, 0xff0c1a4d);
                float m = (h[i][0] + h[i][1]) / 2;
                text(c, head[i], m, 63, 30, 0xffffe6a0);
                text(c, "" + value[i], m, 115, 46, -1);
            }
            int shown = state == 3 ? stars : shots <= 20 + level / 4 ? 3 : shots <= 35 + level / 4 ? 2 : 1;
            for (int i = 0; i < 3; i++) text(c, "★", 420 + i * 52, 160, 52, i < shown ? 0xffffc928 : 0xff66552a);

            for (int r = 0; r < ROWS; r++) for (int k = 0; k < cols(r); k++)
                if (grid[r][k] >= 0) ball(c, grid[r][k], cx(r, k), cy(r), R);

            if (aiming && !flying) {
                float dx = aimX - 470, dy = Math.min(aimY - 1290, -80), len = (float) Math.hypot(dx, dy);
                float px = 470, py = 1290, sx = dx / len * 55, sy = dy / len * 55;
                for (int i = 0; i < 12; i++) {
                    px += sx; py += sy;
                    if (px < R || px > W - R) { sx = -sx; px += 2 * sx; }
                    if (i > 0) { p.setColor(0xff8fe0ff); c.drawCircle(px, py, 9, p); }
                }
            }
            box(c, 390, 1210, 550, 1370, 0xff0c1a4d);
            ball(c, flying ? next : cur, 470, 1290, 58);
            ball(c, next, 470, 1420, 42);
            text(c, "⇄", 565, 1438, 60, 0xffffc928);
            if (flying) ball(c, cur, x, y, R);

            int[] icon = {RAINBOW, BOMB, BOLT, 4};
            for (int i = 0; i < 4; i++) {
                float m = powerX[i];
                box(c, m - 80, 1495, m + 80, 1655, uses[i] > 0 ? 0xff1456d8 : 0xff444a66);
                ball(c, icon[i], m, 1555, 43);
                text(c, powerNames[i], m, 1635, 28, -1);
                p.setColor(0xffd91f2a); c.drawCircle(m + 65, 1505, 27, p);
                text(c, "" + uses[i], m + 65, 1517, 34, -1);
            }
            for (Iterator<float[]> it = parts.iterator(); it.hasNext(); ) {
                float[] q = it.next();
                q[0] += q[2] * dt; q[1] += q[3] * dt; q[3] += 900 * dt; q[4] -= dt * 1.4f;
                if (q[4] <= 0) { it.remove(); continue; }
                p.setColor((int) q[5]); p.setAlpha((int) (255 * q[4]));
                c.drawCircle(q[0], q[1], 4 + 9 * q[4], p);
            }
            p.setAlpha(255);
            c.restore();
            if (System.currentTimeMillis() < toastEnd) {
                box(c, 120, 850, 820, 930, 0xee0c1a4d);
                text(c, toast, 470, 903, 34, 0xffffe6a0);
            }
            if (state != 0) {
                c.drawColor(0xaa000020);
                box(c, 170, 720, 770, 950, 0xff0c1a4d);
                text(c, state == 1 ? "إيقاف مؤقت" : state == 2 ? "انتهت اللعبة" : "أحسنت! فزت", 470, 820, 60, -1);
                text(c, "اضغط للمتابعة", 470, 900, 38, 0xffffe6a0);
            }
            postInvalidateOnAnimation();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float tx = (e.getX() - ox) / scale, ty = (e.getY() - oy) / scale;
            int a = e.getAction();
            if (a == MotionEvent.ACTION_DOWN) {
                aiming = false;
                if (state == 1) state = 0;
                else if (state == 2) { score = 0; save(); start(); }
                else if (state == 3) { level++; start(); }
                else if (tx < 140 && ty < 145) state = 1;
                else if (flying) return true;
                else if (ty > 1490) power(tx);
                else if (ty > 1370 && tx > 390 && tx < 610) { int t = cur; cur = next; next = t; play(sSwap); }
                else aiming = true;
            }
            aimX = tx; aimY = ty;
            if (a == MotionEvent.ACTION_UP && aiming) {
                aiming = false;
                if (state == 0 && !flying && ty < 1230) {
                    float dx = tx - 470, dy = Math.min(ty - 1290, -80), len = (float) Math.hypot(dx, dy);
                    x = 470; y = 1290; vx = dx / len * 1900; vy = dy / len * 1900;
                    flying = true; shots++; performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); play(sShoot);
                }
            }
            if (a == MotionEvent.ACTION_CANCEL) aiming = false;
            return true;
        }

        void power(float tx) {
            for (int i = 0; i < 4; i++) {
                if (Math.abs(tx - powerX[i]) > 80 || uses[i] == 0 || cur >= RAINBOW) continue;
                uses[i]--; play(sSwap);
                prefs.edit().putInt("use" + i, uses[i]).apply();
                if (i < 3) cur = RAINBOW + i;
                else { // wand: clear every bubble of the current color
                    List<int[]> hit = new ArrayList<>();
                    for (int r = 0; r < ROWS; r++) for (int k = 0; k < cols(r); k++)
                        if (grid[r][k] == cur) hit.add(new int[]{r, k});
                    int n = remove(hit);
                    if (n > 0) { settle(n); cur = pick(); next = pick(); }
                    else uses[i]++;
                }
            }
        }
    }
}
