import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.GlyphVector;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.regex.*;
import java.util.stream.*;

/**
 * Regenerates every Kat logo asset, replacing the Telegram ones in place.
 * Run from the repository root:  java Tools/KatBrand.java
 *
 * Tools/kat-logo.svg is the source artwork. It is used in three ways:
 *   full   - white outline, dark blue face and morse code over the blue gradient: launcher icon (and the bot's photo)
 *   free   - blue outline, without a background: splash, intro, QR codes
 *   line   - one colour, outlines only, for buttons, notifications and the themed icon; without the morse code when tiny
 */
public class KatBrand {
    static final Path RES = Paths.get("TMessagesProj/src/main/res");
    // Colours of the artwork, as in the SVG
    static final int[] LINE = {0x4CC9FF, 0x2B8CFF, 0x2563F0}, FACE = {0x2160EA, 0x1238A8}, BACK = {0x5AD1FF, 0x2B8CFF, 0x1C4BE0};
    static final int FLAT_LINE = 0x2B8CFF, FLAT_FACE = 0x1A4CC9, PUPIL = 0x1746C4;
    static final float MID = 0.55f;
    static final double FULL = 0.74;  // width of the logo in a round icon
    static final double GITHUB = 0.84; // the same in the GitHub app's icon

    // launcher icon variant -> gradient (bottom, top)
    static final Map<String, Color[]> BG = Map.of(
            "2_", new Color[]{c(0x0E1424), c(0x1D2B44)},    // Nox
            "3_", new Color[]{c(0x6B7BFF), c(0xF45BD0)},    // Premium
            "4_", new Color[]{c(0x0FA3A3), c(0x4FE0B5)},    // Aqua
            "5_", new Color[]{c(0xFF4D6D), c(0xFFB03A)},    // Turbo
            "6_", new Color[]{c(0xB5652B), c(0xE8A95B)});   // Vintage

    static Color c(int rgb) { return new Color(rgb); }

    // ---------- geometry ----------

    static Area outline, face, eyes, pupils = new Area();
    static List<Shape> dashes = new ArrayList<>();  // the morse code under the head
    static Area all;     // everything, only for its bounds
    static Area line;    // outline, eyes with the pupils cut out and morse code: single-colour use
    static Area small;   // thicker and without the morse code, for tiny sizes
    static Area button;  // the same with the eyes outlined too, for the buttons that open the bot

    static Area stroke(Shape s, double width) {
        return new Area(new BasicStroke((float) width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(s));
    }

    static void load() throws IOException {
        String svg = Files.readString(Paths.get("Tools/kat-logo.svg"));
        Path2D head = parse(attr(tag(svg, "head"), "d"));
        outline = stroke(head, Double.parseDouble(attr(tag(svg, "head"), "stroke-width")));
        face = new Area(head);
        face.subtract(outline);
        eyes = new Area(parse(attr(tag(svg, "eyes"), "d")));
        Matcher m = Pattern.compile("<ellipse([^>]*)/>").matcher(svg);
        while (m.find()) {
            double cx = Double.parseDouble(attr(m.group(1), "cx")), cy = Double.parseDouble(attr(m.group(1), "cy"));
            double rx = Double.parseDouble(attr(m.group(1), "rx")), ry = Double.parseDouble(attr(m.group(1), "ry"));
            pupils.add(new Area(new Ellipse2D.Double(cx - rx, cy - ry, rx * 2, ry * 2)));
        }
        double w = Double.parseDouble(attr(tag(svg, "morse"), "stroke-width"));
        for (String d : attr(tag(svg, "morse"), "d").split("(?=M)")) {
            Rectangle2D r = parse(d).getBounds2D();
            dashes.add(new RoundRectangle2D.Double(r.getX() - w / 2, r.getY() - w / 2, r.getWidth() + w, w, w, w));
        }
        all = new Area(outline);
        for (Shape s : dashes) all.add(new Area(s));
        Area cut = new Area(eyes);
        cut.subtract(pupils);
        line = new Area(all);
        line.add(cut);
        small = stroke(head, 62);
        cut = new Area(eyes);
        for (double cx : new double[]{290, 488}) cut.subtract(new Area(new Ellipse2D.Double(cx - 20, 361 - 48, 40, 96)));
        small.add(cut);
        button = stroke(head, 58);
        button.add(stroke(parse(attr(tag(svg, "eyes"), "d")), 38));
        for (double cx : new double[]{272, 508}) button.add(new Area(new Ellipse2D.Double(cx - 17, 361 - 32, 34, 64)));
    }

    static String tag(String svg, String id) {
        Matcher m = Pattern.compile("<path id=\"" + id + "\"[^>]*/>").matcher(svg);
        if (!m.find()) throw new IllegalStateException("No " + id);
        return m.group();
    }

    static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\s" + name + "=\"([^\"]*)\"").matcher(tag);
        if (!m.find()) throw new IllegalStateException("No " + name + " in " + tag);
        return m.group(1);
    }

    /** SVG path data with the commands M L H V C S Z, absolute or relative. */
    static Path2D parse(String d) {
        Path2D.Double p = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        Matcher m = Pattern.compile("([A-Za-z])([^A-Za-z]*)").matcher(d);
        double x = 0, y = 0, sx = 0, sy = 0, cx = 0, cy = 0;
        while (m.find()) {
            char c = m.group(1).charAt(0), u = Character.toUpperCase(c);
            List<Double> v = new ArrayList<>();
            Matcher n = Pattern.compile("[-+]?(\\d*\\.\\d+|\\d+)").matcher(m.group(2));
            while (n.find()) v.add(Double.parseDouble(n.group()));
            if (u == 'Z') { p.closePath(); x = cx = sx; y = cy = sy; continue; }
            int size = switch (u) { case 'M', 'L' -> 2; case 'H', 'V' -> 1; case 'C' -> 6; case 'S' -> 4; default -> throw new IllegalStateException("Path command " + c); };
            for (int i = 0; i + size <= v.size(); i += size) {
                double ox = c == u ? 0 : x, oy = c == u ? 0 : y;
                switch (u) {
                    case 'M' -> {
                        x = ox + v.get(i); y = oy + v.get(i + 1);
                        if (i == 0) { p.moveTo(x, y); sx = x; sy = y; } else p.lineTo(x, y);
                    }
                    case 'L' -> { x = ox + v.get(i); y = oy + v.get(i + 1); p.lineTo(x, y); }
                    case 'H' -> { x = ox + v.get(i); p.lineTo(x, y); }
                    case 'V' -> { y = oy + v.get(i); p.lineTo(x, y); }
                    default -> {
                        boolean smooth = u == 'S';
                        int k = smooth ? i - 2 : i;
                        double x1 = smooth ? 2 * x - cx : ox + v.get(k), y1 = smooth ? 2 * y - cy : oy + v.get(k + 1);
                        cx = ox + v.get(k + 2); cy = oy + v.get(k + 3);
                        x = ox + v.get(k + 4); y = oy + v.get(k + 5);
                        p.curveTo(x1, y1, cx, cy, x, y);
                    }
                }
                if (u != 'C' && u != 'S') { cx = x; cy = y; }
            }
        }
        return p;
    }

    /** Places a layer of the artwork so that the whole artwork is `width` wide and centred on (cx, cy). */
    static Shape layer(Shape s, double cx, double cy, double width) {
        Rectangle2D b = all.getBounds2D();
        AffineTransform t = new AffineTransform();
        t.translate(cx, cy);
        t.scale(width / b.getWidth(), width / b.getWidth());
        t.translate(-b.getCenterX(), -b.getCenterY());
        return t.createTransformedShape(s);
    }

    /** Scales a shape to `width`, centred on (cx, cy) by its bounding box. */
    static Shape place(Shape s, double cx, double cy, double width) {
        Rectangle2D b = s.getBounds2D();
        AffineTransform t = new AffineTransform();
        t.translate(cx, cy);
        t.scale(width / b.getWidth(), width / b.getWidth());
        t.translate(-b.getCenterX(), -b.getCenterY());
        return t.createTransformedShape(s);
    }

    static Color[] colors(int[] c) { return Arrays.stream(c).mapToObj(Color::new).toArray(Color[]::new); }

    /** Gradient along the diagonal (or down) of the bounds of a shape. */
    static Paint gradient(Rectangle2D b, int[] c, boolean diagonal) {
        return new LinearGradientPaint(new Point2D.Double(b.getMinX(), b.getMinY()), new Point2D.Double(diagonal ? b.getMaxX() : b.getMinX(), b.getMaxY()),
                c.length == 3 ? new float[]{0, MID, 1} : new float[]{0, 1}, colors(c));
    }

    static void fill(Graphics2D g, Shape s, double size, double width, Paint p) {
        g.setPaint(p);
        g.fill(layer(s, size / 2, size / 2, width));
    }

    /** The full logo, on a disc, on a square or (for adaptive foregrounds) without its background. */
    static Painter full(int s, double width, Shape back) {
        return g -> {
            if (back != null) {
                g.setPaint(gradient(new Rectangle2D.Double(0, 0, s, s), BACK, true));
                g.fill(back);
                Area shine = new Area(gloss(0, 0, s));
                shine.intersect(new Area(back));
                g.setPaint(new Color(255, 255, 255, 31));
                g.fill(shine);
            }
            fill(g, face, s, width, gradient(layer(face, s / 2.0, s / 2.0, width).getBounds2D(), FACE, false));
            fill(g, outline, s, width, Color.WHITE);
            fill(g, eyes, s, width, Color.WHITE);
            fill(g, pupils, s, width, new Color(PUPIL));
            for (Shape d : dashes) fill(g, d, s, width, Color.WHITE);
        };
    }

    static Shape disc(int s) { return new Ellipse2D.Double(0, 0, s, s); }

    static Path2D gloss(double x, double y, double s) {
        Path2D p = new Path2D.Double();
        p.moveTo(x, y); p.lineTo(x + s, y); p.lineTo(x + s, y + s * 0.406);
        p.quadTo(x + s / 2, y + s * 0.266, x, y + s / 2);
        p.closePath();
        return p;
    }

    static String hex(int rgb) { return String.format("#%06X", rgb); }

    static String path(String attrs, String fill, Shape s) {
        String d = "android:pathData=\"" + pathData(s) + "\" ";
        return fill.startsWith("#") ? "    <path " + attrs + "android:fillType=\"evenOdd\" android:fillColor=\"" + fill + "\" " + d + "/>\n"
                : "    <path " + attrs + "android:fillType=\"evenOdd\" " + d + ">\n        <aapt:attr name=\"android:fillColor\">\n" + fill + "        </aapt:attr>\n    </path>\n";
    }

    static String gradientXml(Rectangle2D b, int[] c, boolean diagonal) {
        StringBuilder o = new StringBuilder("            <gradient android:type=\"linear\" android:startX=\"" + num(b.getMinX()) + "\" android:startY=\"" + num(b.getMinY())
                + "\" android:endX=\"" + num(diagonal ? b.getMaxX() : b.getMinX()) + "\" android:endY=\"" + num(b.getMaxY()) + "\">\n");
        for (int i = 0; i < c.length; i++) {
            o.append("                <item android:offset=\"").append(c.length == 3 && i == 1 ? MID : i == 0 ? 0 : 1).append("\" android:color=\"").append(hex(c[i])).append("\" />\n");
        }
        return o.append("            </gradient>\n").toString();
    }

    static String vectorTag(int size) {
        return "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    xmlns:aapt=\"http://schemas.android.com/aapt\"\n    android:width=\"" + size + "dp\"\n    android:height=\"" + size
                + "dp\"\n    android:viewportWidth=\"" + size + "\"\n    android:viewportHeight=\"" + size + "\">\n";
    }

    /** The logo without a background; the marks of the morse code are named so that the splash can animate them. */
    static String free(int size, double width, String marks) {
        double c = size / 2.0;
        String stroke = gradientXml(layer(all, c, c, width).getBounds2D(), LINE, true);
        Shape f = layer(face, c, c, width);
        StringBuilder o = new StringBuilder(vectorTag(size));
        o.append(path("", gradientXml(f.getBounds2D(), FACE, false), f));
        o.append(path("", stroke, layer(outline, c, c, width)));
        o.append(path("", "#FFFFFF", layer(eyes, c, c, width)));
        o.append(path("", hex(PUPIL), layer(pupils, c, c, width)));
        for (int i = 0; i < dashes.size(); i++) o.append(path("android:name=\"mark" + i + "\" " + marks, stroke, layer(dashes.get(i), c, c, width)));
        return o.append("</vector>\n").toString();
    }

    /** Splash screen: the dots and dashes of the morse code light up in turn, over and over. */
    static String splash(int size, double width) {
        StringBuilder targets = new StringBuilder();
        for (int i = 0; i < dashes.size(); i++) {
            targets.append("    <target android:name=\"mark").append(i).append("\">\n        <aapt:attr name=\"android:animation\">\n")
                    .append("            <objectAnimator\n                android:duration=\"900\"\n                android:interpolator=\"@android:anim/linear_interpolator\"\n                android:repeatCount=\"infinite\"\n")
                    .append("                android:startOffset=\"").append(i * 80).append("\">\n                <propertyValuesHolder android:propertyName=\"fillAlpha\" android:valueType=\"floatType\">\n");
            for (String k : new String[]{"0\" android:value=\"0.25", "0.2\" android:value=\"1", "0.45\" android:value=\"1", "0.8\" android:value=\"0.25", "1\" android:value=\"0.25"}) {
                targets.append("                    <keyframe android:fraction=\"").append(k).append("\" />\n");
            }
            targets.append("                </propertyValuesHolder>\n            </objectAnimator>\n        </aapt:attr>\n    </target>\n");
        }
        return "<animated-vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    xmlns:aapt=\"http://schemas.android.com/aapt\">\n    <aapt:attr name=\"android:drawable\">\n"
                + free(size, width, "android:fillAlpha=\"0.25\" ").replaceFirst(" xmlns:android=\"[^\"]*\"\\s+xmlns:aapt=\"[^\"]*\"", "") + "    </aapt:attr>\n" + targets + "</animated-vector>\n";
    }

    static String pathData(Shape s) {
        StringBuilder o = new StringBuilder();
        double[] p = new double[6];
        for (PathIterator i = s.getPathIterator(null); !i.isDone(); i.next()) {
            int type = i.currentSegment(p);
            int n = new int[]{1, 1, 2, 3, 0}[type];
            o.append("MLQCZ".charAt(type));
            for (int k = 0; k < n * 2; k++) o.append(k == 0 ? "" : k % 2 == 1 ? "," : " ").append(num(p[k]));
        }
        return o.toString();
    }

    static String svgPath(int color, Shape s) {
        return "<path fill=\"" + hex(color) + "\" fill-rule=\"evenodd\" d=\"" + pathData(layer(s, 75, 75, 112)) + "\" />";
    }

    static String num(double v) {
        String s = String.format(Locale.US, "%.2f", v);
        return s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
    }

    // ---------- raster ----------

    interface Painter { void paint(Graphics2D g); }

    static void png(Path file, int w, int h, Painter painter) throws IOException {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        painter.paint(g);
        g.dispose();
        ImageIO.write(img, "png", file.toFile());
    }

    /** Legacy round launcher icon of an alternative variant. */
    static Painter badge(int s, String variant) {
        return g -> {
            Color[] bg = BG.get(variant);
            g.setPaint(new GradientPaint(0, s, bg[0], 0, 0, bg[1]));
            g.fill(new Ellipse2D.Double(0, 0, s, s));
            g.setColor(Color.WHITE);
            g.fill(place(line, s / 2.0, s / 2.0, s * FULL));
        };
    }

    static Painter white(int[] s, Shape shape, double width) {
        return g -> {
            g.setColor(Color.WHITE);
            g.fill(place(shape, s[0] / 2.0, s[1] / 2.0, s[0] * width));
        };
    }

    static int[] size(Path f) throws IOException {
        if (f.toString().endsWith(".png")) {
            BufferedImage i = ImageIO.read(f.toFile());
            return new int[]{i.getWidth(), i.getHeight()};
        }
        byte[] b = Files.readAllBytes(f);
        String chunk = new String(b, 12, 4, StandardCharsets.US_ASCII);
        if (chunk.equals("VP8L")) {
            int v = (b[21] & 255) | (b[22] & 255) << 8 | (b[23] & 255) << 16 | (b[24] & 255) << 24;
            return new int[]{(v & 0x3FFF) + 1, (v >> 14 & 0x3FFF) + 1};
        }
        if (chunk.equals("VP8X")) return new int[]{1 + (b[24] & 255 | (b[25] & 255) << 8), 1 + (b[27] & 255 | (b[28] & 255) << 8)};
        return new int[]{(b[26] & 255 | (b[27] & 255) << 8) & 0x3FFF, (b[28] & 255 | (b[29] & 255) << 8) & 0x3FFF};
    }

    /** Redraws res/{dir}-*dpi/{name}.{png,webp} at its current size, always as PNG. */
    static int replace(Path res, String name, java.util.function.Function<int[], Painter> f) throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.walk(res, 2)) {
            files = s.filter(p -> p.getFileName().toString().matches(name + "\\.(png|webp)")).toList();
        }
        for (Path p : files) {
            int[] wh = size(p);
            Files.delete(p);
            png(p.resolveSibling(name + ".png"), wh[0], wh[1], f.apply(wh));
        }
        System.out.println(name + ": " + files.size());
        return files.size();
    }

    // ---------- vectors ----------

    static void text(Path p, String s) throws IOException {
        Files.writeString(p, s);
        System.out.println(p.getFileName());
    }

    static String vector(String w, String h, double vw, double vh, String color, String path) {
        return "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                + "    android:width=\"" + w + "\"\n    android:height=\"" + h + "\"\n"
                + "    android:viewportWidth=\"" + num(vw) + "\"\n    android:viewportHeight=\"" + num(vh) + "\">\n"
                + "    <path\n        android:fillColor=\"" + color + "\"\n        android:fillType=\"evenOdd\"\n"
                + "        android:pathData=\"" + path + "\" />\n</vector>\n";
    }

    static Shape word(String name, double capHeight, double baseline) throws Exception {
        Font font = Font.createFont(Font.TRUETYPE_FONT, new File("TMessagesProj/src/main/assets/fonts/rextrabold.ttf")).deriveFont(100f);
        GlyphVector gv = font.createGlyphVector(new java.awt.font.FontRenderContext(null, true, true), name);
        Shape s = gv.getOutline();
        double k = capHeight / gv.getGlyphOutline(0).getBounds2D().getHeight();
        AffineTransform t = new AffineTransform(k, 0, 0, k, -s.getBounds2D().getX() * k, baseline);
        return new Area(t.createTransformedShape(s));
    }

    // ---------- lottie ----------

    /** Lottie paths are cubic only: vertices plus in/out tangents relative to them. */
    static String lottiePaths(Shape s) {
        List<String> out = new ArrayList<>();
        List<double[]> v = new ArrayList<>();  // x, y, inX, inY, outX, outY
        double[] p = new double[6];
        for (PathIterator i = s.getPathIterator(null); !i.isDone(); i.next()) {
            int type = i.currentSegment(p);
            double[] last = v.isEmpty() ? null : v.get(v.size() - 1);
            switch (type) {
                case PathIterator.SEG_MOVETO -> { v.clear(); v.add(new double[]{p[0], p[1], 0, 0, 0, 0}); }
                case PathIterator.SEG_LINETO -> v.add(new double[]{p[0], p[1], 0, 0, 0, 0});
                case PathIterator.SEG_QUADTO -> {
                    last[4] = (p[0] - last[0]) * 2 / 3; last[5] = (p[1] - last[1]) * 2 / 3;
                    v.add(new double[]{p[2], p[3], (p[0] - p[2]) * 2 / 3, (p[1] - p[3]) * 2 / 3, 0, 0});
                }
                case PathIterator.SEG_CUBICTO -> {
                    last[4] = p[0] - last[0]; last[5] = p[1] - last[1];
                    v.add(new double[]{p[4], p[5], p[2] - p[4], p[3] - p[5], 0, 0});
                }
                case PathIterator.SEG_CLOSE -> out.add("{\"ty\":\"sh\",\"ks\":{\"a\":0,\"k\":{\"i\":" + pts(v, 2) + ",\"o\":" + pts(v, 4)
                        + ",\"v\":" + pts(v, 0) + ",\"c\":true}}}");
            }
        }
        return String.join(",", out);
    }

    static String pts(List<double[]> v, int o) {
        return v.stream().map(a -> "[" + num(a[o]) + "," + num(a[o + 1]) + "]").collect(Collectors.joining(",", "[", "]"));
    }

    static String layer(int ind, String name, String shapes, String color, boolean bounce) {
        String ease = "\"i\":{\"x\":[0.6,0.6,0.6],\"y\":[1,1,1]},\"o\":{\"x\":[0.4,0.4,0.4],\"y\":[0,0,0]},";
        String scale = bounce ? "{\"a\":1,\"k\":[{\"t\":20," + ease + "\"s\":[100,100,100]},{\"t\":34," + ease + "\"s\":[86,86,100]},{\"t\":50,"
                + ease + "\"s\":[108,108,100]},{\"t\":64,\"s\":[100,100,100]}]}" : "{\"a\":0,\"k\":[100,100,100]}";
        String tr = "\"p\":{\"a\":0,\"k\":[%s]},\"a\":{\"a\":0,\"k\":[%s]},\"o\":{\"a\":0,\"k\":100},\"r\":{\"a\":0,\"k\":0}";
        return "{\"ddd\":0,\"ind\":" + ind + ",\"ty\":4,\"nm\":\"" + name + "\",\"sr\":1,\"ks\":{" + String.format(tr, "256,256,0", "0,0,0")
                + ",\"s\":" + scale + "},\"ao\":0,\"shapes\":[{\"ty\":\"gr\",\"nm\":\"g\",\"it\":[" + shapes
                + ",{\"ty\":\"fl\",\"c\":{\"a\":0,\"k\":[" + color + "]},\"o\":{\"a\":0,\"k\":100},\"r\":2},{\"ty\":\"tr\","
                + String.format(tr, "0,0", "0,0") + ",\"s\":{\"a\":0,\"k\":[100,100]},\"sk\":{\"a\":0,\"k\":0},\"sa\":{\"a\":0,\"k\":0}}]}],"
                + "\"ip\":0,\"op\":180,\"st\":0,\"bm\":0}";
    }

    static String rgb(int c) { return num((c >> 16 & 255) / 255.0) + "," + num((c >> 8 & 255) / 255.0) + "," + num((c & 255) / 255.0) + ",1"; }

    static void lottie(String file, boolean artwork, double width) throws IOException {
        String whiteRgb = "1,1,1,1";
        String layers = artwork
                ? layer(1, "Pupils", lottiePaths(layer(pupils, 0, 0, width)), rgb(PUPIL), true) + "," + layer(2, "Eyes", lottiePaths(layer(eyes, 0, 0, width)), whiteRgb, true)
                        + "," + layer(3, "Line", lottiePaths(layer(all, 0, 0, width)), rgb(FLAT_LINE), true) + "," + layer(4, "Face", lottiePaths(layer(face, 0, 0, width)), rgb(FLAT_FACE), true)
                        + "," + layer(5, "Disc", lottiePaths(new Ellipse2D.Double(-256, -256, 512, 512)), whiteRgb, false)
                : layer(1, "Cat", lottiePaths(place(line, 0, 0, width)), whiteRgb, true);
        text(RES.resolve("raw/" + file + ".json"), "{\"v\":\"5.5.7\",\"fr\":60,\"ip\":20,\"op\":74,\"w\":512,\"h\":512,\"nm\":\"kat\",\"ddd\":0,\"assets\":[],\"layers\":["
                + layers + "]}");
    }

    // ---------- main ----------

    public static void main(String[] args) throws Exception {
        if (!Files.isDirectory(RES)) throw new IllegalStateException("Run from the repository root");

        load();

        // java Tools/KatBrand.java github: the GitHub app's launcher icon, the same one with a bigger logo, so it can be told apart from Google Play's
        if (args.length > 0 && args[0].equals("github")) {
            Path out = Paths.get("TMessagesProj_App/src/github/res");
            for (String dpi : new String[]{"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"}) {
                Files.createDirectories(out.resolve("mipmap-" + dpi));
                for (String n : new String[]{"ic_launcher", "ic_launcher_round", "icon_foreground", "icon_foreground_round"}) {
                    Files.copy(RES.resolve("mipmap-" + dpi + "/" + n + ".png"), out.resolve("mipmap-" + dpi + "/" + n + ".png"), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            for (String suffix : new String[]{"", "_round"}) {
                replace(out, "ic_launcher" + suffix, s -> full(s[0], s[0] * GITHUB, disc(s[0])));
                replace(out, "icon_foreground" + suffix, s -> full(s[0], s[0] * GITHUB * 72 / 108, null));
            }
            return;
        }

        // Default launcher icon. Adaptive icons show the central 72 of 108dp, so the gradient is drawn for those.
        Rectangle2D shown = new Rectangle2D.Double(18, 18, 72, 72);
        Area shine = new Area(gloss(18, 18, 72));
        shine.add(new Area(new Rectangle2D.Double(0, 0, 108, 18)));
        shine.add(new Area(new Rectangle2D.Double(0, 0, 18, 54)));
        shine.add(new Area(new Rectangle2D.Double(90, 0, 18, 18 + 72 * 0.406)));
        text(RES.resolve("drawable/icon_background_sa.xml"), vectorTag(108) + path("", gradientXml(shown, BACK, true), new Rectangle2D.Double(0, 0, 108, 108))
                + path("", "#1FFFFFFF", shine) + "</vector>\n");
        for (String suffix : new String[]{"", "_round"}) replace(RES, "ic_launcher" + suffix, s -> full(s[0], s[0] * FULL, disc(s[0])));
        replace(Paths.get("TMessagesProj_AppStandalone/src/main/res"), "ic_launcher_sa", s -> full(s[0], s[0] * FULL, disc(s[0])));
        for (String suffix : new String[]{"", "_round", "_sa"}) {
            // Nox and Aqua have no foreground of their own upstream
            for (String v : new String[]{"2_", "4_"}) for (String dpi : new String[]{"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"}) {
                Files.copy(RES.resolve("mipmap-" + dpi + "/icon_3_foreground" + suffix + ".png"),
                        RES.resolve("mipmap-" + dpi + "/icon_" + v + "foreground" + suffix + ".png"), StandardCopyOption.REPLACE_EXISTING);
            }
            replace(RES, "icon_foreground" + suffix, s -> full(s[0], s[0] * FULL * 72 / 108, null));
        }

        // Alternative icons: white mark over a gradient
        for (String v : BG.keySet()) {
            for (String suffix : new String[]{"", "_round"}) replace(RES, "icon_" + v + "launcher" + suffix, s -> badge(s[0], v));
            replace(Paths.get("TMessagesProj_AppStandalone/src/main/res"), "icon_" + v + "launcher_sa", s -> badge(s[0], v));
            for (String suffix : new String[]{"", "_round", "_sa"}) {
                replace(RES, "icon_" + v + "foreground" + suffix, s -> white(s, line, FULL * 72 / 108));
            }
            Path gradient = RES.resolve("drawable/icon_" + v + "background_sa.xml");
            if (Files.exists(gradient)) {
                Color[] bg = BG.get(v);
                text(gradient, String.format("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<shape xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
                        + "    <gradient\n        android:type=\"linear\"\n        android:angle=\"90\"\n        android:startColor=\"#%06X\"\n        android:endColor=\"#%06X\" />\n</shape>\n",
                        bg[0].getRGB() & 0xFFFFFF, bg[1].getRGB() & 0xFFFFFF));
            }
        }
        text(RES.resolve("drawable/icon_plane.xml"), vector("108dp", "108dp", 108, 108, "#FFFFFF", pathData(place(line, 54, 54, 72 * FULL))));

        // In-app logos
        for (String n : new String[]{"ic_launcher_dr", "logo_middle"}) replace(RES, n, s -> full(s[0], s[0] * FULL, disc(s[0])));
        for (String n : new String[]{"notification", "menu_invit_telegram"}) replace(RES, n, s -> white(s, small, 0.96));
        replace(RES, "intro_tg_plane", s -> g -> { });  // the intro draws kat_logo in place of disc and plane
        text(RES.resolve("drawable/kat_logo.xml"), free(150, 116, ""));
        text(RES.resolve("drawable/tg_splash_320.xml"), splash(320, 170));
        text(RES.resolve("drawable/kat_bot.xml"), vector("24dp", "24dp", 24, 24, "#FFFFFF", pathData(place(button, 12, 12, 21))));

        // Wordmarks: the intro one is drawn centred in a fixed frame, the chat list one is left aligned
        Shape w = word("Kat", 38, 47);
        double ww = w.getBounds2D().getWidth();
        text(RES.resolve("drawable/telegram_logo.xml"), vector("83dp", "19dp", 249, 57, "#FFFFFFFF",
                pathData(AffineTransform.getTranslateInstance((249 - ww) / 2, 0).createTransformedShape(w))));
        w = word("Kat Messenger", 40, 47);
        ww = Math.ceil(w.getBounds2D().getWidth()) + 2;
        text(RES.resolve("drawable/telegram_logo_2.xml"), vector(num(ww / 2.989) + "dp", "20.41dp", ww, 61, "#FFFFFFFF", pathData(w)));

        lottie("qr_code_logo", true, 380);
        lottie("plane_logo_plain", false, 440);
        text(RES.resolve("raw/qr_logo.svg"), "<?xml version=\"1.0\" encoding=\"UTF-8\"?><svg width=\"150px\" height=\"150px\" viewBox=\"0 0 150 150\" version=\"1.1\" xmlns=\"http://www.w3.org/2000/svg\">"
                + "<circle fill=\"#FFFFFF\" cx=\"75\" cy=\"75\" r=\"75\" />" + svgPath(FLAT_FACE, face) + svgPath(FLAT_LINE, all) + svgPath(0xFFFFFF, eyes) + svgPath(PUPIL, pupils) + "</svg>");
    }
}
