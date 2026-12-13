package com.playrang.rangstudio;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.Random;

/**
 * v5.1 on-device illustrated scenes (Canvas only, no network): a background per place (haveli, house, room, village,
 * forest, city, river, school, temple, palace, market, road, park; day or night) and simple cartoon characters (man,
 * woman, boy, girl, old man, old woman) with blinking eyes, a mouth that opens with the narration, clothes in the
 * colours of the character sheet, idle bob, gestures and a walk. Layout and animation curves: {@link CartoonLayout}.
 */
final class CartoonRenderer {
    private CartoonRenderer() {}

    static final class Pose {
        float eye = 1f, mouth = 0f, bob = 0f, legPhase = 0f, t = 0f;
        int dir = 1;              // 1 looks right, -1 left
        boolean speaking;
        String mood = "";         // happy, sad, scared, surprised, think, talk, walk
    }

    private static Paint fill(int c) { Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); p.setColor(c); p.setStyle(Paint.Style.FILL); return p; }

    private static Paint stroke(int c, float w) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(c);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        return p;
    }

    static int shade(int c, float k) {
        int a = c >>> 24, r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        if (k < 1) { r = (int) (r * k); g = (int) (g * k); b = (int) (b * k); }
        else { r = (int) (r + (255 - r) * (k - 1)); g = (int) (g + (255 - g) * (k - 1)); b = (int) (b + (255 - b) * (k - 1)); }
        return (a << 24) | (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, b);
    }

    private static int alpha(int c, int a) { return (c & 0x00FFFFFF) | (a << 24); }

    // ================================================================== backgrounds
    static void background(Canvas c, int w, int h, String kind, boolean night, int seed) {
        Random r = new Random(seed * 31L + kind.hashCode());
        boolean indoor = "room".equals(kind);
        float horizon = h * (w < h ? 0.55f : 0.62f);
        if (indoor) { room(c, w, h, night, r); return; }
        sky(c, w, h, horizon, night, r, kind);
        switch (kind) {
            case "haveli": hills(c, w, horizon, night, r, 0xFF6D7F5A); haveli(c, w, h, horizon, night, r, false); ground(c, w, h, horizon, night, 0xFFB9975B, true); break;
            case "palace": haveli(c, w, h, horizon, night, r, true); ground(c, w, h, horizon, night, 0xFFD8C08A, true); break;
            case "house": hills(c, w, horizon, night, r, 0xFF7FA35B); trees(c, w, horizon, night, r, 2, 0.9f); house(c, w * 0.5f, horizon, Math.min(w, h) * 0.62f, night, r, 0xFFF2C38B); ground(c, w, h, horizon, night, 0xFF8DBB5A, false); break;
            case "village": hills(c, w, horizon, night, r, 0xFF86A95C); trees(c, w, horizon, night, r, 3, 0.8f); village(c, w, horizon, night, r); ground(c, w, h, horizon, night, 0xFFC8A464, false); break;
            case "forest": hills(c, w, horizon, night, r, 0xFF3E6B3A); forest(c, w, h, horizon, night, r); ground(c, w, h, horizon, night, 0xFF4F7F3A, false); break;
            case "city": case "market": city(c, w, h, horizon, night, r, "market".equals(kind)); road(c, w, h, horizon, night); break;
            case "river": hills(c, w, horizon, night, r, 0xFF6F9A55); river(c, w, h, horizon, night, r); break;
            case "school": hills(c, w, horizon, night, r, 0xFF86A95C); trees(c, w, horizon, night, r, 2, 0.9f); school(c, w, horizon, Math.min(w, h), night, r); ground(c, w, h, horizon, night, 0xFF9CC069, false); break;
            case "temple": hills(c, w, horizon, night, r, 0xFF8AA36A); temple(c, w, horizon, Math.min(w, h) * (w < h ? 1f : 0.74f), night); ground(c, w, h, horizon, night, 0xFFD7B98A, true); break;
            case "road": hills(c, w, horizon, night, r, 0xFF86A95C); trees(c, w, horizon, night, r, 4, 0.7f); road(c, w, h, horizon, night); break;
            default: hills(c, w, horizon, night, r, 0xFF7FB05E); trees(c, w, horizon, night, r, 4, 1f); ground(c, w, h, horizon, night, 0xFF8CC063, false); bushes(c, w, horizon, night, r); break;
        }
        if (night) vignette(c, w, h, 0x99000010);
        else vignette(c, w, h, 0x33000000);
    }

    private static void sky(Canvas c, int w, int h, float horizon, boolean night, Random r, String kind) {
        Paint p = new Paint();
        if (night) p.setShader(new LinearGradient(0, 0, 0, horizon, 0xFF0B1033, 0xFF3B2A63, Shader.TileMode.CLAMP));
        else p.setShader(new LinearGradient(0, 0, 0, horizon, 0xFF5EB6F2, 0xFFFFE2B8, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, horizon + 2, p);
        float m = Math.min(w, h);
        if (night) {
            Paint st = fill(0xFFFFFFFF);
            for (int i = 0; i < 70; i++) {
                st.setAlpha(90 + r.nextInt(165));
                c.drawCircle(r.nextFloat() * w, r.nextFloat() * horizon * 0.8f, 0.6f + r.nextFloat() * m * 0.004f, st);
            }
            float mx = w * 0.78f, my = horizon * 0.22f, mr = m * 0.075f;
            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            glow.setShader(new RadialGradient(mx, my, mr * 3, 0x55FFF5C0, 0x00FFF5C0, Shader.TileMode.CLAMP));
            c.drawCircle(mx, my, mr * 3, glow);
            c.drawCircle(mx, my, mr, fill(0xFFFFF6D5));
            c.drawCircle(mx + mr * 0.3f, my - mr * 0.2f, mr * 0.18f, fill(0x22000000));
            c.drawCircle(mx - mr * 0.35f, my + mr * 0.3f, mr * 0.12f, fill(0x22000000));
        } else {
            float sx = w * 0.82f, sy = horizon * 0.2f, sr = m * 0.06f;
            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            glow.setShader(new RadialGradient(sx, sy, sr * 3.2f, 0x88FFF3B0, 0x00FFF3B0, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, sr * 3.2f, glow);
            c.drawCircle(sx, sy, sr, fill(0xFFFFE066));
            for (int i = 0; i < 3; i++) cloud(c, r.nextFloat() * w, horizon * (0.12f + r.nextFloat() * 0.35f), m * (0.07f + r.nextFloat() * 0.05f));
        }
    }

    private static void cloud(Canvas c, float x, float y, float s) {
        Paint p = fill(0xEEFFFFFF);
        c.drawCircle(x, y, s, p);
        c.drawCircle(x - s * 1.1f, y + s * 0.3f, s * 0.7f, p);
        c.drawCircle(x + s * 1.1f, y + s * 0.25f, s * 0.75f, p);
        c.drawRoundRect(new RectF(x - s * 1.8f, y + s * 0.1f, x + s * 1.8f, y + s * 0.9f), s * 0.4f, s * 0.4f, p);
    }

    private static void hills(Canvas c, int w, float horizon, boolean night, Random r, int col) {
        int a = night ? shade(col, 0.35f) : shade(col, 1.15f), b = night ? shade(col, 0.28f) : col;
        Path p = new Path();
        p.moveTo(0, horizon);
        float x = 0;
        p.lineTo(0, horizon - w * 0.08f);
        while (x < w) {
            float nx = x + w * (0.25f + r.nextFloat() * 0.2f);
            p.quadTo((x + nx) / 2, horizon - w * (0.12f + r.nextFloat() * 0.1f), nx, horizon - w * (0.04f + r.nextFloat() * 0.05f));
            x = nx;
        }
        p.lineTo(w, horizon);
        p.close();
        Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
        pp.setShader(new LinearGradient(0, horizon - w * 0.2f, 0, horizon, a, b, Shader.TileMode.CLAMP));
        c.drawPath(p, pp);
    }

    private static void ground(Canvas c, int w, int h, float horizon, boolean night, int col, boolean paved) {
        Paint p = new Paint();
        int top = night ? shade(col, 0.38f) : col, bot = night ? shade(col, 0.25f) : shade(col, 0.8f);
        p.setShader(new LinearGradient(0, horizon, 0, h, top, bot, Shader.TileMode.CLAMP));
        c.drawRect(0, horizon, w, h, p);
        Paint line = stroke(night ? 0x22FFFFFF : 0x22000000, Math.max(1, h * 0.002f));
        if (paved) {
            for (int i = 1; i < 7; i++) { float y = horizon + (h - horizon) * (i * i) / 49f; c.drawLine(0, y, w, y, line); }
        } else {
            Random r = new Random(col);
            Paint g = stroke(night ? 0x33A0C080 : 0x55406020, Math.max(1.5f, h * 0.003f));
            for (int i = 0; i < 40; i++) {
                float x = r.nextFloat() * w, y = horizon + (h - horizon) * (0.1f + r.nextFloat() * 0.9f), s = h * 0.012f;
                c.drawLine(x, y, x - s * 0.4f, y - s, g);
                c.drawLine(x, y, x + s * 0.4f, y - s, g);
            }
        }
    }

    private static void tree(Canvas c, float x, float base, float s, boolean night, int leaf) {
        int trunk = night ? 0xFF2E2117 : 0xFF6B4423;
        int l1 = night ? shade(leaf, 0.35f) : leaf, l2 = night ? shade(leaf, 0.45f) : shade(leaf, 1.18f);
        c.drawRect(x - s * 0.07f, base - s * 0.55f, x + s * 0.07f, base, fill(trunk));
        Paint a = fill(l1), b = fill(l2);
        c.drawCircle(x, base - s * 0.75f, s * 0.32f, a);
        c.drawCircle(x - s * 0.25f, base - s * 0.6f, s * 0.24f, a);
        c.drawCircle(x + s * 0.25f, base - s * 0.62f, s * 0.25f, a);
        c.drawCircle(x - s * 0.08f, base - s * 0.85f, s * 0.16f, b);
    }

    private static void trees(Canvas c, int w, float horizon, boolean night, Random r, int n, float scale) {
        for (int i = 0; i < n; i++) {
            float x = (i + 0.5f) * w / n + (r.nextFloat() - 0.5f) * w * 0.15f;
            if (Math.abs(x - w / 2f) < w * 0.18f) x += (x < w / 2f ? -1 : 1) * w * 0.18f;
            tree(c, x, horizon + w * 0.01f, w * (0.16f + r.nextFloat() * 0.06f) * scale, night, 0xFF3F8F3A);
        }
    }

    private static void bushes(Canvas c, int w, float horizon, boolean night, Random r) {
        Paint p = fill(night ? 0xFF1E3A1E : 0xFF4E9A3E);
        for (int i = 0; i < 6; i++) {
            float x = r.nextFloat() * w, s = w * (0.03f + r.nextFloat() * 0.03f);
            c.drawCircle(x, horizon + s * 0.4f, s, p);
            c.drawCircle(x + s, horizon + s * 0.5f, s * 0.8f, p);
        }
        Paint f = fill(night ? 0xFF8A6A90 : 0xFFFF7FA8);
        for (int i = 0; i < 10; i++) c.drawCircle(r.nextFloat() * w, horizon + r.nextFloat() * w * 0.05f, w * 0.006f, f);
    }

    private static void window(Canvas c, float l, float t, float ww, float wh, boolean night, boolean arch, Random r) {
        boolean lit = night && r.nextFloat() < 0.6f;
        Paint glass = fill(lit ? 0xFFFFC85A : night ? 0xFF1B1F33 : 0xFF6FA8C8);
        Paint frame = fill(night ? 0xFF3A2A20 : 0xFF7A4A2A);
        if (arch) {
            Path p = new Path();
            p.moveTo(l, t + wh);
            p.lineTo(l, t + ww / 2);
            p.quadTo(l, t, l + ww / 2, t);
            p.quadTo(l + ww, t, l + ww, t + ww / 2);
            p.lineTo(l + ww, t + wh);
            p.close();
            c.save();
            c.translate(-ww * 0.08f, -ww * 0.08f);
            c.scale(1f, 1f);
            c.restore();
            c.drawPath(p, frame);
            c.save();
            c.translate(l + ww / 2, t + wh / 2);
            c.scale(0.8f, 0.86f);
            c.translate(-(l + ww / 2), -(t + wh / 2));
            c.drawPath(p, glass);
            c.restore();
        } else {
            c.drawRect(l, t, l + ww, t + wh, frame);
            c.drawRect(l + ww * 0.1f, t + wh * 0.1f, l + ww * 0.9f, t + wh * 0.9f, glass);
            c.drawLine(l + ww / 2, t, l + ww / 2, t + wh, stroke(frame.getColor(), ww * 0.07f));
        }
        if (lit) {
            Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
            g.setShader(new RadialGradient(l + ww / 2, t + wh / 2, ww * 1.4f, 0x44FFC85A, 0x00FFC85A, Shader.TileMode.CLAMP));
            c.drawCircle(l + ww / 2, t + wh / 2, ww * 1.4f, g);
        }
    }

    private static void haveli(Canvas c, int w, int h, float horizon, boolean night, Random r, boolean palace) {
        int wall = palace ? 0xFFF3D9A4 : 0xFFC9A27A;
        if (night) wall = shade(wall, palace ? 0.5f : 0.38f);
        int trim = night ? shade(0xFF8C5A3C, 0.5f) : 0xFF8C5A3C;
        float bw = w * (w < h ? 0.86f : 0.72f), bh = (w < h ? h * 0.30f : h * 0.36f), l = (w - bw) / 2, t = horizon - bh;
        c.drawRect(l, t, l + bw, horizon, fill(wall));
        if (!palace) { // weathered patches + cracks
            Paint stain = fill(night ? 0x33000000 : 0x26553311);
            for (int i = 0; i < 6; i++) c.drawOval(new RectF(l + r.nextFloat() * bw * 0.9f, t + r.nextFloat() * bh * 0.8f, l + r.nextFloat() * bw * 0.9f + bw * 0.1f, t + r.nextFloat() * bh * 0.8f + bh * 0.12f), stain);
            Paint crack = stroke(night ? 0x66000000 : 0x55402010, Math.max(1, w * 0.003f));
            for (int i = 0; i < 3; i++) {
                float x = l + r.nextFloat() * bw, y = t + r.nextFloat() * bh * 0.5f;
                Path p = new Path();
                p.moveTo(x, y);
                for (int k = 0; k < 4; k++) { x += (r.nextFloat() - 0.5f) * bw * 0.05f; y += bh * 0.06f; p.lineTo(x, y); }
                c.drawPath(p, crack);
            }
        }
        // cornice + parapet
        c.drawRect(l - bw * 0.02f, t - bh * 0.05f, l + bw * 1.02f, t + bh * 0.03f, fill(trim));
        c.drawRect(l, t + bh * 0.48f, l + bw, t + bh * 0.52f, fill(trim));
        // domes / chhatris
        int dome = night ? shade(palace ? 0xFFE8C060 : 0xFFB08868, 0.45f) : (palace ? 0xFFE8C060 : 0xFFB08868);
        float[] dx = palace ? new float[]{0.12f, 0.5f, 0.88f} : new float[]{0.15f, 0.85f};
        for (float f : dx) {
            float cx = l + bw * f, ds = bw * (f == 0.5f ? 0.16f : 0.09f);
            c.drawRect(cx - ds * 0.6f, t - bh * 0.05f - ds * 0.5f, cx + ds * 0.6f, t - bh * 0.05f, fill(wall));
            c.drawArc(new RectF(cx - ds * 0.7f, t - bh * 0.05f - ds * 1.4f, cx + ds * 0.7f, t - bh * 0.05f - ds * 0.1f), 180, 180, true, fill(dome));
            c.drawLine(cx, t - bh * 0.05f - ds * 1.25f, cx, t - bh * 0.05f - ds * 1.6f, stroke(dome, Math.max(2, ds * 0.08f)));
        }
        // windows: two floors of arches + a big door
        int cols = 6;
        float ww = bw / (cols * 1.9f);
        for (int row = 0; row < 2; row++) for (int i = 0; i < cols; i++) {
            float x = l + bw * (i + 0.5f) / cols - ww / 2;
            if (row == 1 && (i == cols / 2 - 1 || i == cols / 2)) continue;
            float y = t + bh * (row == 0 ? 0.12f : 0.6f);
            window(c, x, y, ww, bh * 0.28f, night, true, r);
        }
        float dw = bw * 0.16f, dh = bh * 0.42f, dl = w / 2f - dw / 2;
        Path door = new Path();
        door.moveTo(dl, horizon);
        door.lineTo(dl, horizon - dh + dw / 2);
        door.quadTo(dl, horizon - dh, dl + dw / 2, horizon - dh);
        door.quadTo(dl + dw, horizon - dh, dl + dw, horizon - dh + dw / 2);
        door.lineTo(dl + dw, horizon);
        door.close();
        c.drawPath(door, fill(night ? 0xFF1A0F0A : 0xFF5A3420));
        c.drawLine(w / 2f, horizon - dh + dw * 0.3f, w / 2f, horizon, stroke(night ? 0xFF3A2418 : 0xFF3A2010, Math.max(2, dw * 0.04f)));
        if (!palace && night) { // bats
            Paint bat = fill(0xFF05050A);
            for (int i = 0; i < 4; i++) {
                float bx = r.nextFloat() * w, by = t - bh * (0.3f + r.nextFloat() * 0.5f), s = w * 0.018f;
                Path p = new Path();
                p.moveTo(bx, by);
                p.quadTo(bx - s, by - s * 0.8f, bx - s * 2, by - s * 0.2f);
                p.quadTo(bx - s, by, bx, by + s * 0.3f);
                p.quadTo(bx + s, by, bx + s * 2, by - s * 0.2f);
                p.quadTo(bx + s, by - s * 0.8f, bx, by);
                c.drawPath(p, bat);
            }
        }
    }

    private static void house(Canvas c, float cx, float base, float s, boolean night, Random r, int wallCol) {
        int wall = night ? shade(wallCol, 0.42f) : wallCol;
        int roof = night ? 0xFF3A1A14 : 0xFFB5432E;
        float hw = s * 0.42f, hh = s * 0.36f;
        c.drawRect(cx - hw, base - hh, cx + hw, base, fill(wall));
        Path p = new Path();
        p.moveTo(cx - hw * 1.15f, base - hh);
        p.lineTo(cx, base - hh - s * 0.26f);
        p.lineTo(cx + hw * 1.15f, base - hh);
        p.close();
        c.drawPath(p, fill(roof));
        c.drawRect(cx - s * 0.07f, base - hh * 0.62f, cx + s * 0.07f, base, fill(night ? 0xFF24150D : 0xFF6B3E22));
        window(c, cx - hw * 0.8f, base - hh * 0.75f, s * 0.14f, s * 0.13f, night, false, r);
        window(c, cx + hw * 0.8f - s * 0.14f, base - hh * 0.75f, s * 0.14f, s * 0.13f, night, false, r);
    }

    private static void village(Canvas c, int w, float horizon, boolean night, Random r) {
        for (int i = 0; i < 3; i++) {
            float cx = w * (0.15f + 0.35f * i) + (r.nextFloat() - 0.5f) * w * 0.05f, s = w * (0.2f + r.nextFloat() * 0.06f);
            if (i == 1) { cx = w * 0.5f; s *= 0.8f; }
            int mud = night ? 0xFF5A4030 : 0xFFD9A066;
            c.drawRect(cx - s * 0.4f, horizon - s * 0.32f, cx + s * 0.4f, horizon, fill(mud));
            Path roof = new Path();
            roof.moveTo(cx - s * 0.55f, horizon - s * 0.3f);
            roof.quadTo(cx, horizon - s * 0.85f, cx + s * 0.55f, horizon - s * 0.3f);
            roof.close();
            c.drawPath(roof, fill(night ? 0xFF4A3A1A : 0xFFC9A44A));
            Paint straw = stroke(night ? 0x55302010 : 0x66806020, Math.max(1, s * 0.012f));
            for (int k = -4; k <= 4; k++) c.drawLine(cx + k * s * 0.1f, horizon - s * 0.32f, cx + k * s * 0.05f, horizon - s * 0.55f, straw);
            c.drawRect(cx - s * 0.08f, horizon - s * 0.2f, cx + s * 0.08f, horizon, fill(night ? 0xFF1E140C : 0xFF6A4020));
        }
        // well
        float wx = w * 0.82f, ws = w * 0.07f;
        c.drawRect(wx - ws, horizon + ws * 0.2f, wx + ws, horizon + ws * 1.1f, fill(night ? 0xFF555060 : 0xFFA9A9B0));
        c.drawLine(wx - ws, horizon + ws * 0.2f, wx - ws, horizon - ws, stroke(0xFF6B4423, ws * 0.12f));
        c.drawLine(wx + ws, horizon + ws * 0.2f, wx + ws, horizon - ws, stroke(0xFF6B4423, ws * 0.12f));
        c.drawLine(wx - ws, horizon - ws, wx + ws, horizon - ws, stroke(0xFF6B4423, ws * 0.12f));
    }

    private static void forest(Canvas c, int w, int h, float horizon, boolean night, Random r) {
        for (int layer = 0; layer < 3; layer++) {
            int n = 7 - layer * 2;
            for (int i = 0; i < n; i++) {
                float x = (i + r.nextFloat()) * w / n;
                float s = w * (0.18f + layer * 0.08f) * (0.85f + r.nextFloat() * 0.3f);
                if (layer == 2 && Math.abs(x - w / 2f) < w * 0.25f) x = x < w / 2f ? x - w * 0.25f : x + w * 0.25f;
                int leaf = layer == 0 ? 0xFF2F6B35 : layer == 1 ? 0xFF3C8A3E : 0xFF4FA34A;
                if (r.nextBoolean() || layer == 0) pine(c, x, horizon + layer * h * 0.02f, s, night, leaf);
                else tree(c, x, horizon + layer * h * 0.02f, s, night, leaf);
            }
        }
        if (night) { // fireflies
            Paint f = fill(0xCCE8FF70);
            for (int i = 0; i < 18; i++) c.drawCircle(r.nextFloat() * w, horizon - r.nextFloat() * h * 0.2f, w * 0.004f, f);
        }
    }

    private static void pine(Canvas c, float x, float base, float s, boolean night, int leaf) {
        int col = night ? shade(leaf, 0.35f) : leaf;
        c.drawRect(x - s * 0.04f, base - s * 0.2f, x + s * 0.04f, base, fill(night ? 0xFF2A1C10 : 0xFF5B3A1E));
        for (int k = 0; k < 3; k++) {
            Path p = new Path();
            float y = base - s * 0.15f - k * s * 0.22f, hw = s * (0.28f - k * 0.06f);
            p.moveTo(x - hw, y);
            p.lineTo(x, y - s * 0.38f);
            p.lineTo(x + hw, y);
            p.close();
            c.drawPath(p, fill(k == 2 ? shade(col, 1.1f) : col));
        }
    }

    private static void city(Canvas c, int w, int h, float horizon, boolean night, Random r, boolean market) {
        float x = -w * 0.02f;
        while (x < w) {
            float bw = w * (0.12f + r.nextFloat() * 0.12f), bh = h * (0.12f + r.nextFloat() * (market ? 0.12f : 0.3f));
            int[] cols = {0xFF7E8FA8, 0xFFA88C7E, 0xFF8EA87E, 0xFFB5A27A, 0xFF9C7EA8};
            int col = cols[r.nextInt(cols.length)];
            c.drawRect(x, horizon - bh, x + bw, horizon, fill(night ? shade(col, 0.35f) : col));
            for (float wy = horizon - bh + bw * 0.12f; wy < horizon - bw * 0.25f; wy += bw * 0.22f)
                for (float wx = x + bw * 0.12f; wx < x + bw - bw * 0.2f; wx += bw * 0.25f) {
                    boolean lit = night ? r.nextFloat() < 0.55f : false;
                    c.drawRect(wx, wy, wx + bw * 0.13f, wy + bw * 0.12f, fill(lit ? 0xFFFFD36B : night ? 0xFF22263A : 0xFFCFE6F5));
                }
            if (market) { // awning
                int[] aw = {0xFFE53935, 0xFF1E88E5, 0xFFFDD835, 0xFF43A047};
                Paint a = fill(night ? shade(aw[r.nextInt(4)], 0.5f) : aw[r.nextInt(4)]);
                c.drawRect(x + bw * 0.05f, horizon - bh * 0.35f, x + bw * 0.95f, horizon - bh * 0.25f, a);
            }
            x += bw + w * 0.01f;
        }
        if (night) {
            Paint lamp = fill(0xFFFFE08A);
            for (int i = 0; i < 3; i++) {
                float lx = w * (0.15f + 0.35f * i);
                c.drawLine(lx, horizon + h * 0.04f, lx, horizon - h * 0.12f, stroke(0xFF333333, w * 0.008f));
                c.drawCircle(lx, horizon - h * 0.12f, w * 0.015f, lamp);
            }
        }
    }

    private static void road(Canvas c, int w, int h, float horizon, boolean night) {
        c.drawRect(0, horizon, w, h, fill(night ? 0xFF2E3A2A : 0xFF8CBF5E));
        Path p = new Path();
        p.moveTo(w * 0.42f, horizon);
        p.lineTo(w * 0.58f, horizon);
        p.lineTo(w * 1.1f, h);
        p.lineTo(-w * 0.1f, h);
        p.close();
        c.drawPath(p, fill(night ? 0xFF2A2A30 : 0xFF6E6E78));
        Paint dash = stroke(night ? 0xAAE0E0A0 : 0xFFF5F5F5, Math.max(2, w * 0.008f));
        for (int i = 0; i < 6; i++) {
            float f0 = i / 6f, f1 = f0 + 0.07f;
            c.drawLine(w / 2f, horizon + (h - horizon) * f0 * f0, w / 2f, horizon + (h - horizon) * f1 * f1, dash);
        }
    }

    private static void river(Canvas c, int w, int h, float horizon, boolean night, Random r) {
        float bank = horizon + (h - horizon) * (w < h ? 0.18f : 0.32f);
        Paint water = new Paint();
        water.setShader(new LinearGradient(0, horizon, 0, bank, night ? 0xFF1A2A55 : 0xFF4FA3E0, night ? 0xFF0E1838 : 0xFF2B78C2, Shader.TileMode.CLAMP));
        c.drawRect(0, horizon, w, bank, water);
        Paint wave = stroke(night ? 0x55A0C0FF : 0x88FFFFFF, Math.max(1.5f, w * 0.004f));
        for (int i = 0; i < 14; i++) {
            float x = r.nextFloat() * w, y = horizon + (bank - horizon) * r.nextFloat(), s = w * 0.03f;
            c.drawArc(new RectF(x - s, y - s * 0.3f, x, y + s * 0.3f), 200, 140, false, wave);
        }
        if (night) c.drawOval(new RectF(w * 0.72f, horizon + (bank - horizon) * 0.2f, w * 0.84f, horizon + (bank - horizon) * 0.3f), fill(0x44FFF6D5));
        // boat
        float bx = w * 0.3f, by = horizon + (bank - horizon) * 0.45f, bs = w * 0.12f;
        Path boat = new Path();
        boat.moveTo(bx - bs, by);
        boat.quadTo(bx, by + bs * 0.45f, bx + bs, by);
        boat.close();
        c.drawPath(boat, fill(night ? 0xFF3A2416 : 0xFF8B5A2B));
        c.drawLine(bx, by, bx, by - bs * 0.9f, stroke(0xFF5B3A1E, bs * 0.05f));
        Path sail = new Path();
        sail.moveTo(bx, by - bs * 0.85f);
        sail.lineTo(bx + bs * 0.55f, by - bs * 0.1f);
        sail.lineTo(bx, by - bs * 0.1f);
        sail.close();
        c.drawPath(sail, fill(night ? 0xFF8A8070 : 0xFFF7F1E3));
        // near bank
        Paint g = new Paint();
        g.setShader(new LinearGradient(0, bank, 0, h, night ? 0xFF2E3E26 : 0xFF9CCB6A, night ? 0xFF1C2818 : 0xFF6E9E48, Shader.TileMode.CLAMP));
        Path b = new Path();
        b.moveTo(0, bank + h * 0.02f);
        b.quadTo(w * 0.5f, bank - h * 0.02f, w, bank + h * 0.015f);
        b.lineTo(w, h);
        b.lineTo(0, h);
        b.close();
        c.drawPath(b, g);
    }

    private static void school(Canvas c, int w, float horizon, float m, boolean night, Random r) {
        int wall = night ? 0xFF6A4A3A : 0xFFE8B07A;
        float bw = w * 0.7f, bh = m * 0.3f, l = (w - bw) / 2;
        c.drawRect(l, horizon - bh, l + bw, horizon, fill(wall));
        c.drawRect(l - bw * 0.03f, horizon - bh - m * 0.03f, l + bw * 1.03f, horizon - bh, fill(night ? 0xFF4A2A20 : 0xFFB5432E));
        for (int i = 0; i < 5; i++) if (i != 2) window(c, l + bw * (i + 0.5f) / 5 - bw * 0.05f, horizon - bh * 0.75f, bw * 0.1f, bh * 0.35f, night, false, r);
        c.drawRect(w / 2f - bw * 0.06f, horizon - bh * 0.55f, w / 2f + bw * 0.06f, horizon, fill(night ? 0xFF24150D : 0xFF6B3E22));
        // flag pole with tricolour
        float fx = l + bw * 1.08f, top = horizon - bh * 1.7f;
        c.drawLine(fx, horizon, fx, top, stroke(0xFF9E9E9E, Math.max(2, m * 0.008f)));
        float fw = m * 0.12f, fh = m * 0.025f;
        c.drawRect(fx, top, fx + fw, top + fh, fill(0xFFFF9933));
        c.drawRect(fx, top + fh, fx + fw, top + 2 * fh, fill(0xFFFFFFFF));
        c.drawRect(fx, top + 2 * fh, fx + fw, top + 3 * fh, fill(0xFF138808));
        c.drawCircle(fx + fw / 2, top + 1.5f * fh, fh * 0.4f, stroke(0xFF000080, Math.max(1, fh * 0.12f)));
    }

    private static void temple(Canvas c, int w, float horizon, float m, boolean night) {
        int stone = night ? 0xFF7A5A40 : 0xFFE6A55A, dark = night ? 0xFF4A3420 : 0xFFC07A35;
        float cx = w / 2f, bw = m * 0.5f, bh = m * 0.22f;
        // steps
        for (int i = 0; i < 3; i++) c.drawRect(cx - bw * (0.75f - i * 0.05f), horizon - (i + 1) * m * 0.02f, cx + bw * (0.75f - i * 0.05f), horizon - i * m * 0.02f, fill(i % 2 == 0 ? dark : stone));
        float base = horizon - m * 0.06f;
        c.drawRect(cx - bw / 2, base - bh, cx + bw / 2, base, fill(stone));
        // shikhara (curved spire)
        Path p = new Path();
        p.moveTo(cx - bw * 0.42f, base - bh);
        p.cubicTo(cx - bw * 0.42f, base - bh - m * 0.25f, cx - bw * 0.12f, base - bh - m * 0.4f, cx, base - bh - m * 0.46f);
        p.cubicTo(cx + bw * 0.12f, base - bh - m * 0.4f, cx + bw * 0.42f, base - bh - m * 0.25f, cx + bw * 0.42f, base - bh);
        p.close();
        c.drawPath(p, fill(stone));
        Paint rib = stroke(dark, Math.max(1.5f, m * 0.006f));
        for (int k = 1; k < 5; k++) {
            float y = base - bh - m * 0.08f * k;
            float hw = bw * 0.42f * (1 - k * k / 30f);
            c.drawLine(cx - hw, y, cx + hw, y, rib);
        }
        c.drawCircle(cx, base - bh - m * 0.47f, m * 0.02f, fill(0xFFFFC107));
        // flag
        c.drawLine(cx, base - bh - m * 0.48f, cx, base - bh - m * 0.6f, stroke(0xFF6B4423, Math.max(2, m * 0.005f)));
        Path fl = new Path();
        fl.moveTo(cx, base - bh - m * 0.6f);
        fl.lineTo(cx + m * 0.08f, base - bh - m * 0.57f);
        fl.lineTo(cx, base - bh - m * 0.54f);
        fl.close();
        c.drawPath(fl, fill(0xFFFF7A00));
        // door with glow
        c.drawArc(new RectF(cx - bw * 0.14f, base - bh * 0.8f, cx + bw * 0.14f, base - bh * 0.4f), 180, 180, true, fill(night ? 0xFFFFB74D : 0xFF5A3420));
        c.drawRect(cx - bw * 0.14f, base - bh * 0.6f, cx + bw * 0.14f, base, fill(night ? 0xFFFFB74D : 0xFF5A3420));
        // bells / diyas
        Paint diya = fill(0xFFFFD54F);
        for (int i = -2; i <= 2; i++) if (i != 0) c.drawCircle(cx + i * bw * 0.22f, base - m * 0.01f, m * 0.008f, diya);
    }

    private static void room(Canvas c, int w, int h, boolean night, Random r) {
        float floorY = h * (w < h ? 0.58f : 0.66f);
        int wallA = night ? 0xFF3A2F4A : 0xFFF3D6A8, wallB = night ? 0xFF2A2238 : 0xFFE8BF86;
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, 0, 0, floorY, wallA, wallB, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, floorY, p);
        Paint fl = new Paint();
        fl.setShader(new LinearGradient(0, floorY, 0, h, night ? 0xFF4A3020 : 0xFFB0703F, night ? 0xFF2E1E14 : 0xFF8A5530, Shader.TileMode.CLAMP));
        c.drawRect(0, floorY, w, h, fl);
        Paint board = stroke(night ? 0x33000000 : 0x33402010, Math.max(1, h * 0.002f));
        for (int i = 1; i < 6; i++) { float y = floorY + (h - floorY) * i * i / 36f; c.drawLine(0, y, w, y, board); }
        c.drawRect(0, floorY - h * 0.012f, w, floorY, fill(night ? 0xFF2A1C14 : 0xFF8A5A30));
        // window with curtains
        float m = Math.min(w, h), ww = m * 0.34f, wh = m * 0.3f, wl = w * 0.5f - ww / 2, wt = floorY * 0.18f;
        Paint sky = new Paint();
        sky.setShader(new LinearGradient(0, wt, 0, wt + wh, night ? 0xFF0B1033 : 0xFF7EC8F5, night ? 0xFF2B2050 : 0xFFE8F6FF, Shader.TileMode.CLAMP));
        c.drawRect(wl, wt, wl + ww, wt + wh, sky);
        if (night) { c.drawCircle(wl + ww * 0.7f, wt + wh * 0.3f, m * 0.035f, fill(0xFFFFF6D5)); }
        Paint fr = stroke(night ? 0xFF2A1C14 : 0xFF7A4A2A, m * 0.012f);
        c.drawRect(wl, wt, wl + ww, wt + wh, fr);
        c.drawLine(wl + ww / 2, wt, wl + ww / 2, wt + wh, fr);
        c.drawLine(wl, wt + wh / 2, wl + ww, wt + wh / 2, fr);
        int cur = night ? 0xFF6A2040 : 0xFFD84B6A;
        Path cl = new Path();
        cl.moveTo(wl - m * 0.06f, wt - m * 0.03f);
        cl.lineTo(wl + ww * 0.18f, wt - m * 0.03f);
        cl.quadTo(wl + ww * 0.05f, wt + wh * 0.5f, wl + ww * 0.12f, wt + wh * 1.08f);
        cl.lineTo(wl - m * 0.06f, wt + wh * 1.08f);
        cl.close();
        c.drawPath(cl, fill(cur));
        c.save();
        c.translate(w, 0);
        c.scale(-1, 1);
        Path cr = new Path();
        float wl2 = w - (wl + ww);
        cr.moveTo(wl2 - m * 0.06f, wt - m * 0.03f);
        cr.lineTo(wl2 + ww * 0.18f, wt - m * 0.03f);
        cr.quadTo(wl2 + ww * 0.05f, wt + wh * 0.5f, wl2 + ww * 0.12f, wt + wh * 1.08f);
        cr.lineTo(wl2 - m * 0.06f, wt + wh * 1.08f);
        cr.close();
        c.drawPath(cr, fill(cur));
        c.restore();
        // picture frame + lamp / diya shelf
        c.drawRect(w * 0.08f, floorY * 0.22f, w * 0.08f + m * 0.14f, floorY * 0.22f + m * 0.11f, fill(night ? 0xFF4A3420 : 0xFF8A5A30));
        c.drawRect(w * 0.08f + m * 0.012f, floorY * 0.22f + m * 0.012f, w * 0.08f + m * 0.128f, floorY * 0.22f + m * 0.098f, fill(night ? 0xFF2A4A3A : 0xFF7FB89A));
        float lx = w * 0.88f;
        c.drawLine(lx, floorY, lx, floorY - m * 0.25f, stroke(night ? 0xFF555555 : 0xFF6D4C41, m * 0.012f));
        Path shade = new Path();
        shade.moveTo(lx - m * 0.06f, floorY - m * 0.22f);
        shade.lineTo(lx - m * 0.035f, floorY - m * 0.31f);
        shade.lineTo(lx + m * 0.035f, floorY - m * 0.31f);
        shade.lineTo(lx + m * 0.06f, floorY - m * 0.22f);
        shade.close();
        c.drawPath(shade, fill(night ? 0xFFFFD27A : 0xFFF5E6C8));
        if (night) {
            Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
            g.setShader(new RadialGradient(lx, floorY - m * 0.24f, m * 0.4f, 0x66FFD27A, 0x00FFD27A, Shader.TileMode.CLAMP));
            c.drawCircle(lx, floorY - m * 0.24f, m * 0.4f, g);
        }
        // rug
        c.drawOval(new RectF(w * 0.18f, floorY + (h - floorY) * 0.35f, w * 0.82f, floorY + (h - floorY) * 0.75f), fill(night ? 0xFF4A1A2A : 0xFFC0392B));
        c.drawOval(new RectF(w * 0.24f, floorY + (h - floorY) * 0.42f, w * 0.76f, floorY + (h - floorY) * 0.68f), stroke(night ? 0xFF8A6A3A : 0xFFF4D03F, m * 0.008f));
        if (night) vignette(c, w, h, 0x88000010); else vignette(c, w, h, 0x22000000);
    }

    private static void vignette(Canvas c, int w, int h, int col) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = (float) Math.hypot(w, h) * 0.62f;
        p.setShader(new RadialGradient(w / 2f, h / 2f, r, new int[]{0x00000000, 0x00000000, col}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
    }

    // ================================================================== characters
    /** Draws one character standing with its feet at (cx, feetY), height H (children are drawn smaller inside it). */
    static void character(Canvas c, StoryPlan.Character ch, float cx, float feetY, float H, Pose pose) {
        String body = CartoonLayout.body(ch);
        boolean child = body.equals("boy") || body.equals("girl");
        boolean old = body.startsWith("old");
        boolean female = body.equals("woman") || body.equals("girl") || body.equals("oldwoman");
        float s = child ? H * 0.74f : old ? H * 0.94f : H;     // actual height
        int skin = CartoonLayout.skin(ch);
        String clothes = ch == null ? "" : ch.clothes;
        int top = CartoonLayout.color(clothes, 0, female ? 0xFFE91E63 : 0xFF1E63C6);
        int bottom = CartoonLayout.color(clothes, 1, female ? shade(top, 0.75f) : 0xFF37474F);
        int hair = old ? 0xFFE8E8E8 : 0xFF1B1210;
        float headR = s * (child ? 0.15f : 0.12f);
        float y0 = feetY - s * pose.bob * 0;  // bob applied below via translate
        c.save();
        c.translate(cx, y0 - s * pose.bob);

        // shadow
        c.drawOval(new RectF(-s * 0.2f, -s * 0.02f + s * pose.bob, s * 0.2f, s * 0.025f + s * pose.bob), fill(0x44000000));

        float hipY = -s * (child ? 0.36f : 0.44f);
        float shoulderY = -s + headR * 2.05f + s * 0.015f;
        float bodyW = s * (child ? 0.17f : female ? 0.17f : 0.2f);
        boolean longDress = female && !body.equals("girl");      // saree / long kurti
        boolean dhoti = body.equals("oldman");

        // legs
        float leg = s * (child ? 0.055f : 0.06f);
        float swing = pose.legPhase * 0.35f;
        Paint legP = stroke(longDress ? skin : (body.equals("boy") ? skin : bottom), leg);
        drawLeg(c, -bodyW * 0.35f, hipY, swing, s, legP, leg, body.equals("boy") ? bottom : 0, skin, longDress);
        drawLeg(c, bodyW * 0.35f, hipY, -swing, s, legP, leg, body.equals("boy") ? bottom : 0, skin, longDress);

        // torso / dress
        Paint topP = fill(top);
        Path torso = new Path();
        if (longDress) {
            float hem = -s * 0.06f;
            torso.moveTo(-bodyW * 0.55f, shoulderY);
            torso.lineTo(bodyW * 0.55f, shoulderY);
            torso.quadTo(bodyW * 0.7f, hipY, bodyW * 1.05f, hem);
            torso.lineTo(-bodyW * 1.05f, hem);
            torso.quadTo(-bodyW * 0.7f, hipY, -bodyW * 0.55f, shoulderY);
            torso.close();
            c.drawPath(torso, topP);
            // border / pallu
            Paint border = fill(bottom == top ? shade(top, 0.6f) : bottom);
            c.drawRect(-bodyW * 1.05f, hem - s * 0.03f, bodyW * 1.05f, hem, border);
            Path pallu = new Path();
            pallu.moveTo(bodyW * 0.55f * pose.dir, shoulderY);
            pallu.lineTo(bodyW * 0.15f * pose.dir, shoulderY);
            pallu.lineTo(-bodyW * 0.75f * pose.dir, hipY + s * 0.05f);
            pallu.lineTo(-bodyW * 0.35f * pose.dir, hipY + s * 0.1f);
            pallu.close();
            c.drawPath(pallu, fill(shade(top, 0.82f)));
            c.drawLine(bodyW * 0.15f * pose.dir, shoulderY, -bodyW * 0.75f * pose.dir, hipY + s * 0.05f, stroke(border.getColor(), s * 0.012f));
        } else if (body.equals("girl")) {
            float hem = hipY + s * 0.12f;
            torso.moveTo(-bodyW * 0.5f, shoulderY);
            torso.lineTo(bodyW * 0.5f, shoulderY);
            torso.lineTo(bodyW * 1.0f, hem);
            torso.lineTo(-bodyW * 1.0f, hem);
            torso.close();
            c.drawPath(torso, topP);
            Paint dot = fill(0xCCFFFFFF);
            for (int i = 0; i < 6; i++) c.drawCircle(-bodyW * 0.6f + i * bodyW * 0.25f, hem - s * 0.04f - (i % 2) * s * 0.04f, s * 0.008f, dot);
        } else {
            float hem = hipY + s * (dhoti ? 0.08f : 0.1f);   // kurta reaches below the hip
            torso.moveTo(-bodyW * 0.55f, shoulderY);
            torso.lineTo(bodyW * 0.55f, shoulderY);
            torso.lineTo(bodyW * 0.62f, hem);
            torso.lineTo(-bodyW * 0.62f, hem);
            torso.close();
            c.drawPath(torso, topP);
            c.drawLine(0, shoulderY + s * 0.02f, 0, shoulderY + s * 0.12f, stroke(shade(top, 0.7f), s * 0.008f));
            for (int i = 0; i < 3; i++) c.drawCircle(0, shoulderY + s * (0.04f + i * 0.035f), s * 0.006f, fill(shade(top, 0.6f)));
            if (old) { // shawl
                Path sh = new Path();
                sh.moveTo(-bodyW * 0.6f, shoulderY);
                sh.lineTo(bodyW * 0.6f, shoulderY);
                sh.lineTo(bodyW * 0.3f, shoulderY + s * 0.12f);
                sh.lineTo(-bodyW * 0.3f, shoulderY + s * 0.12f);
                sh.close();
                c.drawPath(sh, fill(0xFF8D6E63));
            }
        }

        // arms (gesture while speaking, swing while walking, up when scared)
        float armLen = s * (child ? 0.26f : 0.3f);
        float gest = pose.speaking ? (float) Math.sin(pose.t * 5.2f) * 18f : 0f;
        float aL = 12f + pose.legPhase * 22f, aR = -12f - pose.legPhase * 22f;
        if ("scared".equals(pose.mood)) { aL = 150f; aR = -150f; }
        else if ("happy".equals(pose.mood) && pose.speaking) { aL = 40f + gest; aR = -130f; }
        else if (pose.speaking) { if (pose.dir > 0) aR = -55f + gest; else aL = 55f - gest; }
        else if ("think".equals(pose.mood)) { if (pose.dir > 0) aR = -150f; else aL = 150f; }
        int sleeve = longDress || body.equals("girl") ? (longDress ? top : skin) : top;
        drawArm(c, -bodyW * 0.55f, shoulderY + s * 0.02f, aL, armLen, s, sleeve, skin);
        drawArm(c, bodyW * 0.55f, shoulderY + s * 0.02f, aR, armLen, s, sleeve, skin);
        if (old && !female) { // walking stick
            float sx = bodyW * 1.1f * pose.dir;
            c.drawLine(sx, shoulderY + armLen * 0.9f, sx + s * 0.02f * pose.dir, 0, stroke(0xFF6D4C41, s * 0.018f));
        }

        // neck + head
        float headCy = shoulderY - headR * 0.95f;
        c.drawRect(-s * 0.025f, headCy + headR * 0.6f, s * 0.025f, shoulderY + s * 0.01f, fill(shade(skin, 0.88f)));
        drawHead(c, 0, headCy, headR, skin, hair, body, female, child, old, pose, ch);
        c.restore();
    }

    private static void drawLeg(Canvas c, float x, float hipY, float swing, float s, Paint p, float w, int shorts, int skin, boolean hidden) {
        float len = -hipY - s * 0.03f;
        float fx = x + (float) Math.sin(swing) * len, fy = hipY + (float) Math.cos(swing) * len;
        if (!hidden) {
            c.drawLine(x, hipY, fx, fy, p);
            if (shorts != 0) { // shorts cover the upper half
                float mx = x + (fx - x) * 0.45f, my = hipY + (fy - hipY) * 0.45f;
                c.drawLine(x, hipY, mx, my, stroke(shorts, w * 1.35f));
            }
        }
        Paint shoe = fill(0xFF3E2723);
        float dir = swing >= 0 ? 1 : 1;
        c.drawOval(new RectF(fx - s * 0.045f + s * 0.01f * dir, fy - s * 0.015f, fx + s * 0.055f, fy + s * 0.02f), shoe);
    }

    private static void drawArm(Canvas c, float x, float y, float deg, float len, float s, int sleeve, int skin) {
        double a = Math.toRadians(deg);
        float ex = x + (float) Math.sin(a) * len, ey = y + (float) Math.cos(a) * len;
        float mx = x + (ex - x) * 0.55f, my = y + (ey - y) * 0.55f;
        c.drawLine(x, y, ex, ey, stroke(skin, s * 0.045f));
        c.drawLine(x, y, mx, my, stroke(sleeve, s * 0.058f));
        c.drawCircle(ex, ey, s * 0.03f, fill(skin));
    }

    private static void drawHead(Canvas c, float x, float y, float r, int skin, int hair, String body, boolean female, boolean child, boolean old,
                                 Pose pose, StoryPlan.Character ch) {
        int dir = pose.dir;
        Paint hp = fill(hair);
        // hair behind the head
        if (female && !old) {
            if (body.equals("girl")) { // two braids
                for (int k = -1; k <= 1; k += 2) {
                    c.drawLine(x + k * r * 0.85f, y, x + k * r * 1.0f, y + r * 1.5f, stroke(hair, r * 0.32f));
                    c.drawCircle(x + k * r * 1.0f, y + r * 1.55f, r * 0.14f, fill(0xFFE53935));
                }
            } else { // a long braid behind the shoulder away from the viewer's focus
                float bx = x - dir * r * 0.8f;
                c.drawLine(bx, y, bx - dir * r * 0.15f, y + r * 2.6f, stroke(hair, r * 0.34f));
                c.drawCircle(bx - dir * r * 0.15f, y + r * 2.7f, r * 0.12f, fill(0xFFE53935));
            }
        }
        if (old && female) c.drawCircle(x - dir * r * 0.75f, y - r * 0.55f, r * 0.42f, hp); // bun
        // ears + face
        Paint sk = fill(skin);
        c.drawCircle(x - r * 0.95f, y + r * 0.1f, r * 0.2f, sk);
        c.drawCircle(x + r * 0.95f, y + r * 0.1f, r * 0.2f, sk);
        c.drawOval(new RectF(x - r, y - r * 1.02f, x + r, y + r * 1.05f), sk);
        // hair on top
        Path top = new Path();
        if (old && !female) {
            c.drawArc(new RectF(x - r * 1.02f, y - r * 1.05f, x + r * 1.02f, y + r * 0.2f), 160, 220, false, stroke(hair, r * 0.18f));
        } else {
            top.moveTo(x - r * 1.02f, y - r * 0.05f);
            top.cubicTo(x - r * 1.1f, y - r * 1.25f, x + r * 1.1f, y - r * 1.3f, x + r * 1.02f, y - r * 0.05f);
            if (female) top.quadTo(x + r * 0.4f, y - r * 0.75f, x, y - r * 0.82f);
            else top.quadTo(x + r * 0.5f * dir, y - r * 0.55f, x - r * 0.2f * dir, y - r * 0.62f);
            top.quadTo(x - r * 0.6f, y - r * 0.6f, x - r * 1.02f, y - r * 0.05f);
            top.close();
            c.drawPath(top, hp);
            if (female && !old) c.drawLine(x, y - r * 1.02f, x, y - r * 0.8f, stroke(shade(hair, 1.4f), r * 0.04f)); // parting
        }
        // eyes (blink) looking towards dir
        float ex = r * 0.38f, ey = y - r * 0.05f, ew = r * (child ? 0.24f : 0.2f), eh = r * (child ? 0.28f : 0.24f) * Math.max(0.08f, pose.eye);
        if ("surprised".equals(pose.mood) || "scared".equals(pose.mood)) eh *= 1.2f;
        for (int k = -1; k <= 1; k += 2) {
            float cx = x + k * ex;
            if (pose.eye < 0.2f) {
                c.drawLine(cx - ew, ey, cx + ew, ey, stroke(0xFF2B1B14, r * 0.06f));
            } else {
                c.drawOval(new RectF(cx - ew, ey - eh, cx + ew, ey + eh), fill(0xFFFFFFFF));
                float pr = ew * 0.62f;
                float px = cx + dir * ew * 0.3f;
                c.drawCircle(px, ey + eh * 0.1f, Math.min(pr, eh), fill(0xFF3B2314));
                c.drawCircle(px + pr * 0.3f, ey - eh * 0.25f, pr * 0.3f, fill(0xFFFFFFFF));
            }
            // eyebrows by mood
            float tilt = "sad".equals(pose.mood) || "scared".equals(pose.mood) ? -0.18f : "think".equals(pose.mood) ? 0.12f : "surprised".equals(pose.mood) ? 0f : 0.05f;
            float by = ey - r * 0.36f - ("surprised".equals(pose.mood) ? r * 0.08f : 0);
            c.drawLine(cx - ew, by + k * tilt * r * -1, cx + ew, by - k * tilt * r * -1, stroke(old ? 0xFFBDBDBD : 0xFF2B1B14, r * 0.07f));
        }
        if (old) { // round glasses
            Paint g = stroke(0xFF5D4037, r * 0.05f);
            c.drawCircle(x - ex, ey, ew * 1.35f, g);
            c.drawCircle(x + ex, ey, ew * 1.35f, g);
            c.drawLine(x - ex + ew * 1.35f, ey, x + ex - ew * 1.35f, ey, g);
        }
        // nose
        c.drawArc(new RectF(x + dir * r * 0.02f - r * 0.1f, y + r * 0.1f, x + dir * r * 0.02f + r * 0.1f, y + r * 0.32f), 20, 140, false, stroke(shade(skin, 0.72f), r * 0.05f));
        // cheeks
        c.drawCircle(x - r * 0.55f, y + r * 0.38f, r * 0.15f, fill(0x33FF5A5A));
        c.drawCircle(x + r * 0.55f, y + r * 0.38f, r * 0.15f, fill(0x33FF5A5A));
        // moustache for grown men
        if (!female && !child) {
            Path m = new Path();
            m.moveTo(x - r * 0.32f, y + r * 0.5f);
            m.quadTo(x, y + r * 0.36f, x + r * 0.32f, y + r * 0.5f);
            m.quadTo(x, y + r * 0.45f, x - r * 0.32f, y + r * 0.5f);
            c.drawPath(m, stroke(old ? 0xFFE0E0E0 : 0xFF2B1B14, r * 0.09f));
        }
        // mouth: open with the narration, smile / frown at rest
        float my = y + r * 0.62f;
        if (pose.mouth > 0.06f) {
            float mw = r * (0.22f + 0.08f * pose.mouth), mh = r * (0.06f + 0.26f * pose.mouth);
            c.drawOval(new RectF(x - mw, my - mh * 0.5f, x + mw, my + mh), fill(0xFF7A1F1F));
            c.drawOval(new RectF(x - mw * 0.6f, my + mh * 0.3f, x + mw * 0.6f, my + mh * 0.95f), fill(0xFFE57373));
        } else if ("sad".equals(pose.mood) || "scared".equals(pose.mood)) {
            c.drawArc(new RectF(x - r * 0.22f, my, x + r * 0.22f, my + r * 0.25f), 200, 140, false, stroke(0xFF7A1F1F, r * 0.07f));
        } else if ("surprised".equals(pose.mood)) {
            c.drawOval(new RectF(x - r * 0.1f, my - r * 0.05f, x + r * 0.1f, my + r * 0.18f), fill(0xFF7A1F1F));
        } else {
            c.drawArc(new RectF(x - r * 0.28f, my - r * 0.2f, x + r * 0.28f, my + r * 0.14f), 20, 140, false, stroke(0xFF7A1F1F, r * 0.07f));
        }
        if (female && !child) c.drawCircle(x, ey - r * 0.42f, r * 0.06f, fill(0xFFD32F2F)); // bindi
    }
}
