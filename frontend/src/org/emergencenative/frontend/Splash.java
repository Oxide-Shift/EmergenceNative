// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * The picture a game starts on: the game's own key art, blurred and darkened, with its emblem and name in the
 * middle. The launcher melts its stage into this (the same art, blurred in place, the name flying up from the
 * rail), and the game's host opens on exactly the same two images, so the hand-over shows no seam: the host then
 * adds the shader bar, the numbers and the time left over it (GameHostActivity).
 *
 * Two files in the app's private storage, rewritten for every start: the background (JPEG, the screen's size)
 * and the logo (PNG with transparency), plus where the logo sits as fractions of the screen. Strings for the host
 * go along translated, since the host has no translation tables of its own.
 */
final class Splash {
    static final String EXTRA_BG = "en.splash_bg", EXTRA_LOGO = "en.splash_logo", EXTRA_RECT = "en.splash_logo_rect",
            EXTRA_TEXT = "en.splash_text";

    /**
     * Shown one at a time while shaders are prepared. True things about how this works; nothing about where game
     * files or updates come from.
     */
    static String[] FACTS() {
        return new String[]{
                T.t("Every game here was translated from Xbox 360 code into code this device runs directly."),
                T.t("A shader is a small program that tells the graphics chip how a surface looks. One chapter can use thousands."),
                T.t("The Xbox 360's graphics chip spoke its own shader language. Each shader is rebuilt for this device, once."),
                T.t("The Xbox 360 drew each frame in two halves to fit its 10 MB of fast video memory."),
                T.t("The 360 placed its anti-aliasing samples in its own pattern. Matching it exactly keeps faces and armour lit correctly."),
                T.t("New areas get their shaders built while the level loads, before you walk in."),
                T.t("Press Home during play to pause, change brightness, or end your session."),
                T.t("Your achievements from all four games live together in Emergence Native."),
                T.t("The menu music, Year Zero, was made for Emergence Native."),
                // How it is made.
                T.t("The Xbox 360's processor stored numbers with the most significant byte first. This device does the opposite, so the translated code swaps byte order whenever it touches game memory."),
                T.t("The Xbox 360 had three processor cores with two threads each: six hardware threads the games were written around."),
                T.t("Xenos, the Xbox 360's graphics chip, was the first console GPU with unified shaders: any of its units could run vertex or pixel work."),
                T.t("All four games ran in 512 MB of memory, shared between the processor and the graphics chip."),
                T.t("Xenos did its blending and depth tests inside 10 MB of memory on a separate die. Here that work is redone in ordinary graphics memory."),
                T.t("Each Xbox 360 shader is translated from its original microcode into SPIR-V, the shader format Vulkan understands."),
                T.t("The graphics driver Emergence Native uses by default is a tuned build of Turnip, the open-source Vulkan driver for Adreno chips."),
                T.t("Gears of War was one of the first games built on Unreal Engine 3. All four games here run on it."),
                T.t("Gears of War: Judgment was co-developed by People Can Fly, the studio behind Bulletstorm."),
                // The world.
                T.t("The Pendulum Wars between the COG and the Union of Independent Republics lasted 79 years, fought largely over Imulsion."),
                T.t("Weeks after Emergence Day, the COG turned the Hammer of Dawn on its own cities to keep them from the Locust. It is remembered as the Hammer Strikes."),
                T.t("Jacinto survived because it stood on a granite plateau the Locust could not tunnel through. For years it was humanity's last city."),
                T.t("Marcus Fenix was sentenced to 40 years for leaving his post at Ephyra to save his father. Dom got him out four years in."),
                T.t("Kryll swarms shred anything caught outside the light. General RAAM could bend them into a living shield."),
                T.t("Berserkers are blind. They hunt by sound and smell, and every one ever seen has been female."),
                T.t("The Sires found at New Hope Research Facility were what remained of COG experiments on people, decades before Emergence Day."),
                T.t("Imulsion is not just fuel. It is a living organism, and its spread into Locust and human bodies created the Lambent."),
                T.t("To flood the Locust's tunnels, the COG sank Jacinto, its last stronghold, into the Hollow."),
                T.t("Adam Fenix's device on Azura destroyed all Imulsion, the Lambent and the Locust with it. He was infected himself, so it killed him too. Not every Locust was gone: 25 years later they returned as the Swarm."),
                T.t("Before he was a Gear, Augustus Cole was a Thrashball star for the Cougars."),
                T.t("Judgment is told as testimony: Kilo Squad on trial for firing an experimental Lightmass Missile without orders."),
                T.t("Queen Myrrah looks entirely human, and she knew Adam Fenix long before the war."),
                T.t("The Retro Lancer is the Pendulum Wars rifle that came before the chainsaw Lancer. Its bayonet charge dates from that war."),
                T.t("Dom searched Locust prisons for years for his wife Maria, taken in the chaos after Emergence Day."),
                T.t("The Riftworm swallowed whole cities, Ilima among them. Delta stopped it from the inside by cutting through its hearts."),
                // From the books and comics, and after the trilogy.
                T.t("Before Emergence Day, Vold RAAM led the Bloodied Vanguard against the Lambent in the Hollow. In the comic The Rise of RAAM, he went around Uzil Sraak, his own general, to tell Queen Myrrah the war was being lost."),
                T.t("Myrrah rewarded RAAM by making him Uzil, the Horde's highest general, and demoted Sraak to RAAM's old rank of Vold. RAAM had started out as a common Drone."),
                T.t("Skorge trained as a Kantus acolyte under Ketor Vrol. When Vrol died, Skorge became Ketor himself: High Priest of the Trinity of Worms."),
                T.t("RAAM chose Skorge as his successor. As Ketor and Uzil at once, Skorge was the first Locust to hold the Horde's highest religious and military ranks together: its pope and its commander in one."),
                T.t("Michael Barrick first appeared in the comics as the lone survivor of a squad lost in the Pirnah Badlands. He returned in Gears 3's RAAM's Shadow, evacuating Ilima with Zeta Squad."),
                T.t("Alex Brand was put into the COG's birthing program and abused there for years. When she was declared barren, she was sent to boot camp at eighteen and became a front-line Gear."),
                T.t("During the Locust War, the COG expected every fertile woman to bear children for the war effort. Women found unable to conceive were sent to other war work, including combat."),
                T.t("After the war, Mina Jinn ran a fertility program for women who could not conceive. Anya, by then First Minister, volunteered, and JD Fenix was born."),
                T.t("Anya Stroud became First Minister of the rebuilt COG. She died when JD was six; Gears 5 hints it was complications from trying for a second child."),
                T.t("Sofia Hendrik was training as an Onyx Guard cadet when the Locust hit Halvo Bay. In Aftermath, Paduk tells Baird and Cole she was taken by rogue Gears, and hints that they assaulted and killed her."),
                T.t("Damon Baird went on to build the DeeBee robots that keep order in the cities of Gears 4. The name comes from his initials."),
                T.t("The Locust bodies left after Azura sealed themselves in cocoons the COG could not destroy, so it buried them by the thousands."),
                T.t("At Aspho Point, the COG raided a UIR research base and came away with the plans for the Hammer of Dawn, the weapon that decided the Pendulum Wars."),
                T.t("Carlos Santiago, Dom's older brother, died at Aspho Fields. Marcus won the Embry Star there, and for years would not tell Dom how Carlos died."),
                T.t("Major Helena Stroud, Anya's mother, was also killed at Aspho Fields."),
                T.t("When Marcus left his post during the fall of Ephyra, the position he was meant to hold was lost. Hoffman pushed for his court-martial and held it against him for years."),
                T.t("Marcus went to prison for a father who was still alive: the Onyx Guard had pulled Adam Fenix from the rubble and hidden him on Azura.")};
    }

    final Bitmap bg, logo;
    final RectF at;   // where the logo sits on the background, in its pixels

    private Splash(Bitmap bg, Bitmap logo, RectF at) { this.bg = bg; this.logo = logo; this.at = at; }

    /** The two pictures for a game at the stage's size. Never null: without key art the ground is a dark red. */
    static Splash make(Context c, Games.Game g, int w, int h) {
        w = Math.max(320, w); h = Math.max(180, h);
        Bitmap bg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bg);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Bitmap art = GameArt.bg(g);
        if (art == null) art = GameArt.menu(g);
        if (art != null) {
            // A cheap, wide blur: down to a sliver and back up twice, which smears like a large Gaussian.
            Bitmap soft = art.getConfig() == Bitmap.Config.HARDWARE ? art.copy(Bitmap.Config.ARGB_8888, false) : art;
            if (soft != null) {
                // A real blur, done small: the art at an eighth of the screen, three box passes each way (which
                // together come out as a smooth Gaussian), then stretched back up with filtering. A simple shrink
                // and stretch alone leaves visible blocks.
                int sw = Math.max(16, w / 8), sh = Math.max(9, h / 8);
                Bitmap small = Bitmap.createScaledBitmap(soft, sw, sh, true);
                Bitmap blurred = small.copy(Bitmap.Config.ARGB_8888, true);
                if (small != blurred) small.recycle();
                boxBlur(blurred, Math.max(2, sw / 60), 3);
                // Cover the screen like the stage does: keep the aspect, crop the sides.
                float k = Math.max(w / (float) sw, h / (float) sh) * 1.06f;
                float dw = sw * k, dh = sh * k;
                cv.drawBitmap(blurred, null, new RectF((w - dw) / 2f, (h - dh) * 0.3f, (w + dw) / 2f, (h - dh) * 0.3f + dh), p);
                blurred.recycle();
                if (soft != art) soft.recycle();
            }
            // Iron and smoke: most of the colour drained, darker still, a low crimson wash at the foot.
            Paint gray = new Paint();
            android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
            cm.setSaturation(0.45f);
            gray.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
            Bitmap copy = bg.copy(Bitmap.Config.ARGB_8888, false);
            cv.drawBitmap(copy, 0, 0, gray);
            copy.recycle();
            cv.drawColor(0xA8000000);
            Paint wash = new Paint();
            wash.setShader(new LinearGradient(0, h * 0.6f, 0, h, 0x00A52630, 0x38A52630, Shader.TileMode.CLAMP));
            cv.drawRect(0, h * 0.6f, w, h, wash);
        } else {
            p.setShader(new LinearGradient(0, 0, 0, h, 0xFF2A0D0C, 0xFF0B0808, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }
        // Vignette: the middle stays readable, the edges sink.
        p.setShader(new RadialGradient(w / 2f, h * 0.42f, Math.max(w, h) * 0.62f,
                new int[]{0x00000000, 0x8C000000, 0xEB000000}, new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, p);
        p.setShader(null);

        Bitmap logo = logo(c, g, h);
        float lx = (w - logo.getWidth()) / 2f, ly = h * 0.16f;
        return new Splash(bg, logo, new RectF(lx, ly, lx + logo.getWidth(), ly + logo.getHeight()));
    }

    /** Box blur of radius r, passes times horizontally and vertically, in place. Small pictures only. */
    private static void boxBlur(Bitmap b, int r, int passes) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h], tmp = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < passes; pass++) {
            blurLine(px, tmp, w, h, r, true);
            blurLine(tmp, px, w, h, r, false);
        }
        b.setPixels(px, 0, w, 0, 0, w, h);
    }

    private static void blurLine(int[] in, int[] out, int w, int h, int r, boolean rows) {
        int lines = rows ? h : w, len = rows ? w : h, div = r * 2 + 1;
        for (int l = 0; l < lines; l++) {
            int sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = in[index(l, Math.max(0, Math.min(len - 1, i)), w, rows)];
                sr += (p >> 16) & 255; sg += (p >> 8) & 255; sb += p & 255;
            }
            for (int i = 0; i < len; i++) {
                out[index(l, i, w, rows)] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int add = in[index(l, Math.min(len - 1, i + r + 1), w, rows)], sub = in[index(l, Math.max(0, i - r), w, rows)];
                sr += ((add >> 16) & 255) - ((sub >> 16) & 255);
                sg += ((add >> 8) & 255) - ((sub >> 8) & 255);
                sb += (add & 255) - (sub & 255);
            }
        }
    }

    private static int index(int line, int i, int w, boolean rows) { return rows ? line * w + i : i * w + line; }

    /** The emblem with its numeral and the name beside it, sized for a screen h pixels tall. */
    static Bitmap logo(Context c, Games.Game g, int h) {
        float u = h / 1080f;
        String[] lines = names(g);
        Paint small = text(46 * u), big = text(92 * u);
        float tw = Math.max(lines[0].isEmpty() ? 0 : small.measureText(lines[0]), big.measureText(lines[1]));
        float omen = 150 * u, gap = 40 * u, pad = 24 * u;
        int bw = Math.round(pad * 2 + omen + gap + tw), bh = Math.round(pad * 2 + Math.max(omen, (lines[0].isEmpty() ? 0 : 52 * u) + 96 * u));
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        float cy = bh / 2f;
        // The emblem: the device's own omen if there is one, else the launcher's seal; with the game's numeral.
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float ox = pad + omen / 2f;
        // The omen pictures are kept on the graphics side (HARDWARE), which a software canvas like this one cannot
        // draw: take an ordinary copy for this one drawing. Without a picture, the seal is drawn as lines.
        Bitmap own = GameArt.omen();
        Bitmap soft = own == null ? null : own.getConfig() == Bitmap.Config.HARDWARE ? own.copy(Bitmap.Config.ARGB_8888, false) : own;
        if (soft != null) {
            float r = omen * 0.46f * 1.04f;
            cv.drawBitmap(soft, null, new RectF(ox - r, cy - r, ox + r, cy + r), p);
            if (soft != own) soft.recycle();
        } else {
            Art.omen(cv, p, ox, cy, omen * 0.46f, Ui.mix(Ui.BLOOD, Ui.BLOOD_HOT, 0.3f), 0, 0);
        }
        if (Ui.locust && g.kind >= Art.I) {
            String n = g.kind == Art.I ? "1" : g.kind == Art.II ? "2" : g.kind == Art.III ? "3" : "j";
            // In the emblem's lower right corner, inside its square, as on the library cards: never over the name.
            Paint num = text(omen * 0.36f);
            num.setTextAlign(Paint.Align.RIGHT);
            float nx = pad + omen * 1.02f, ny = cy + omen * 0.48f;
            num.setStyle(Paint.Style.STROKE); num.setStrokeWidth(omen * 0.07f); num.setColor(0xFF0B0909); num.setShadowLayer(0, 0, 0, 0);
            cv.drawText(n, nx, ny, num);
            num.setStyle(Paint.Style.FILL); num.setColor(g.tint);
            cv.drawText(n, nx, ny, num);
        }
        float tx = pad + omen + gap;
        if (lines[0].isEmpty()) cv.drawText(lines[1], tx, cy + 32 * u, big);
        else {
            cv.drawText(lines[0], tx, cy - 22 * u, small);
            cv.drawText(lines[1], tx, cy + 62 * u, big);
        }
        return b;
    }

    /** Small top line and big line. Judgment carries the series name above its own; the others are one big line. */
    private static String[] names(Games.Game g) {
        String t = g.title.toUpperCase(java.util.Locale.ROOT);
        int colon = t.indexOf(':');
        if (colon > 0) return new String[]{t.substring(0, colon).trim(), t.substring(colon + 1).trim()};
        return new String[]{"", t};
    }

    private static Paint text(float size) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Ui.DISPLAY); p.setTextSize(size); p.setColor(0xFFEFE6D6);
        p.setLetterSpacing(0.04f);
        p.setShadowLayer(size * 0.2f, 0, size * 0.06f, 0xE6000000);
        return p;
    }

    /**
     * Writes both pictures and puts their paths, the logo's place and the host's words on the start intent.
     * Any failure leaves the intent as it was: the host then shows its plain screen.
     */
    void attach(Context c, Intent start) {
        File dir = new File(c.getFilesDir(), "splash");
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        File fb = new File(dir, "bg.jpg"), fl = new File(dir, "logo.png");
        try {
            write(bg, Bitmap.CompressFormat.JPEG, 90, fb);
            write(logo, Bitmap.CompressFormat.PNG, 100, fl);
        } catch (IOException | RuntimeException e) { return; }
        float w = bg.getWidth(), h = bg.getHeight();
        start.putExtra(EXTRA_BG, fb.getPath()).putExtra(EXTRA_LOGO, fl.getPath())
                .putExtra(EXTRA_RECT, new float[]{at.left / w, at.top / h, at.right / w, at.bottom / h})
                .putExtra(EXTRA_TEXT, new String[]{
                        T.t("Preparing shaders"), T.t("Starting game"), T.t("Estimated time left"), T.t("%s elapsed"), T.t("Prepared"),
                        T.t("Xbox 360 shaders are rebuilt for this device's graphics chip. It happens once; later starts are quick."),
                        T.t("About %d min"), T.t("About %d sec"), T.t("Estimating time"), T.t("Still preparing"),
                        T.t("This takes a few minutes the first time"), T.t("Did you know")})
                .putExtra("en.splash_facts", FACTS());
    }

    private static void write(Bitmap b, Bitmap.CompressFormat f, int q, File to) throws IOException {
        File tmp = new File(to.getPath() + ".part");
        try (FileOutputStream out = new FileOutputStream(tmp)) { if (!b.compress(f, q, out)) throw new IOException("compress"); }
        if (!tmp.renameTo(to)) throw new IOException("rename");
    }

    void recycle() { bg.recycle(); logo.recycle(); }
}
