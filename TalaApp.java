import javax.swing.*;
import javax.swing.border.*;
import javax.swing.Timer;
import javax.swing.plaf.LayerUI;
import javax.swing.table.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.function.DoubleConsumer;


/**
 * TALA - Talairon Assistance and Local Action
 * Barangay Talairon Report System (Java Swing; every icon, the logo and the
 * skyline are drawn with Java2D, so no image files are needed).
 *
 * Compile: javac TalaApp.java
 * Run:     java TalaApp
 *
 * Demo logins
 *   Barangay Official : admin / admin123
 *   Resident          : resident / resident123  (or create + verify a new account)
 * Guest reports need no login; use "Track a Report" on the main menu with the reference number.
 * (Resident verification is simulated: the 6-digit code is shown on screen, no SMS is sent.)
 */
public class TalaApp extends JFrame {

    // ================= Theme =================
    static final Color NAVY = new Color(0x12, 0x3B, 0x8C), DEEP = new Color(0x0B, 0x2A, 0x6B),
            BLUE = new Color(0x2F, 0x6F, 0xD6), GOLD = new Color(0xF7, 0xB5, 0x00),
            BG = new Color(0xEE, 0xF4, 0xFC), SOFT = new Color(0xDC, 0xE8, 0xF8),
            GREEN = new Color(0x2E, 0xA8, 0x4F), LINE = new Color(0xC3, 0xCF, 0xE4),
            INK = new Color(0x1B, 0x25, 0x3B), MUTED = new Color(0x6B, 0x77, 0x8C), RED = new Color(0xC0, 0x39, 0x2B);
    static final String FAM;
    static {
        List<String> fams = Arrays
                .asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        FAM = fams.contains("Segoe UI") ? "Segoe UI" : fams.contains("Helvetica Neue") ? "Helvetica Neue" : "SansSerif";
    }

    static Font f(int style, int size) {
        return new Font(FAM, style, size);
    }

    static final int B = Font.BOLD, P = Font.PLAIN;

    static final String[] TYPES = { "Garbage", "Street Light", "Road", "Canal", "Other" };
    static final String[] STATUSES = { "Pending", "In Progress", "Resolved" };
    static final Color[] STATUS_COLORS = { GOLD, BLUE, GREEN };

    static String iconFor(String type) {
        switch (type) {
            case "Garbage":
                return "trash";
            case "Street Light":
                return "light";
            case "Road":
                return "road";
            case "Canal":
                return "drop";
            default:
                return "dots";
        }
    }

    // ================= Model =================
    static class Report {
        int id;
        String type, location, description, name = "", phone = "", date, status = "Pending", remarks = "";
        boolean guest;
        String owner = ""; // username of the resident who filed it ("" for guests / unknown)
        String updated = ""; // date the barangay last updated the status / remarks
        String residentNote = ""; // extra note from the resident (separate from the official's remarks)

        String ref() {
            return String.format("TALA-2026-%04d", id);
        }
    }

    private final List<Report> reports = new ArrayList<>();
    private int counter = 0;
    private boolean guestMode = false;
    private final Stage stage = new Stage();

    static class Account {
        final String user, pass, name, phone, purok;

        Account(String user, String pass, String name, String phone, String purok) {
            this.user = user;
            this.pass = pass;
            this.name = name;
            this.phone = phone;
            this.purok = purok;
        }
    }

    static final String[] CATS = { "News", "Notice", "Advisory", "Announcement" };

    static Color catColor(String c) {
        switch (c) {
            case "News":
                return BLUE;
            case "Notice":
                return GOLD;
            case "Advisory":
                return RED;
            default:
                return GREEN;
        }
    }

    static String catIcon(String c) {
        switch (c) {
            case "News":
                return "news";
            case "Notice":
                return "doc";
            case "Advisory":
                return "alert";
            default:
                return "megaphone";
        }
    }

    static String html(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    static class Update {
        int id;
        String cat, title, body, date, author = "Barangay Official";
    }

    private final List<Update> updates = new ArrayList<>(); // newest first
    private int updCounter = 0;

    private final Map<String, Account> accounts = new LinkedHashMap<>();
    private Account currentUser = null;

    // ================= Animation / drawing utilities =================
    static double ease(double t) {
        return 1 - Math.pow(1 - t, 3);
    }

    static double easeIO(double t) {
        return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
    }

    /** Runs r once on the Swing thread after ms milliseconds. */
    static void later(int ms, Runnable r) {
        Timer t = new Timer(ms, e -> r.run());
        t.setRepeats(false);
        t.start();
    }

    static Color lerp(Color a, Color b, float t) {
        t = Math.max(0, Math.min(1, t));
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** Runs step(t) for t in 0..1 over ms milliseconds on the Swing thread. */
    static Timer anim(int ms, DoubleConsumer step, Runnable done) {
        long start = System.nanoTime();
        Timer[] tm = new Timer[1];
        tm[0] = new Timer(16, e -> {
            double t = Math.min(1, (System.nanoTime() - start) / (ms * 1e6));
            step.accept(t);
            if (t >= 1) {
                tm[0].stop();
                if (done != null)
                    done.run();
            }
        });
        tm[0].start();
        return tm[0];
    }

    static Graphics2D aa(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    static void shadow(Graphics2D g, int x, int y, int w, int h, int r, int a) {
        for (int i = 1; i <= 6; i++) {
            g.setColor(new Color(18, 59, 140, a));
            g.fillRoundRect(x - i, y - i + 4, w + 2 * i, h + 2 * i, r + i, r + i);
        }
    }

    static void text(Graphics2D g, String s, int x, int y, Font f, Color c) {
        g.setFont(f);
        g.setColor(c);
        g.drawString(s, x, y);
    }

    static void ctext(Graphics2D g, String s, int cx, int y, Font f, Color c) {
        g.setFont(f);
        g.setColor(c);
        g.drawString(s, cx - g.getFontMetrics().stringWidth(s) / 2, y);
    }

    static Path2D poly(double... p) {
        Path2D.Double d = new Path2D.Double();
        d.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2)
            d.lineTo(p[i], p[i + 1]);
        d.closePath();
        return d;
    }

    static JLabel L(String t, int style, int size, Color c) {
        JLabel l = new JLabel(t);
        l.setFont(f(style, size));
        l.setForeground(c);
        return l;
    }

    // ================= Vector icons (24x24 design grid) =================
    static class Ico implements Icon {
        final String n;
        final int s;
        final Color c;

        Ico(String n, int s, Color c) {
            this.n = n;
            this.s = s;
            this.c = c;
        }

        public int getIconWidth() {
            return s;
        }

        public int getIconHeight() {
            return s;
        }

        public void paintIcon(Component comp, Graphics g, int x, int y) {
            Graphics2D g2 = aa(g);
            g2.translate(x, y);
            g2.scale(s / 24.0, s / 24.0);
            g2.setColor(c);
            g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            draw(g2);
            g2.dispose();
        }

        void draw(Graphics2D g) {
            switch (n) {
                case "megaphone":
                    g.fill(poly(3, 9, 8, 9, 16, 4, 16, 20, 8, 15, 3, 15));
                    g.drawLine(6, 16, 8, 21);
                    g.drawLine(19, 9, 22, 7);
                    g.drawLine(19, 12, 23, 12);
                    g.drawLine(19, 15, 22, 17);
                    break;
                case "people":
                    g.fillOval(8, 3, 8, 8);
                    g.fill(new Arc2D.Double(4, 13, 16, 16, 0, 180, Arc2D.PIE));
                    g.fillOval(1, 8, 5, 5);
                    g.fillOval(18, 8, 5, 5);
                    break;
                case "shield": {
                    Path2D.Double s = new Path2D.Double();
                    s.moveTo(12, 2);
                    s.lineTo(20, 5);
                    s.lineTo(20, 12);
                    s.curveTo(20, 17, 16, 20, 12, 22);
                    s.curveTo(8, 20, 4, 17, 4, 12);
                    s.lineTo(4, 5);
                    s.closePath();
                    g.fill(s);
                    g.setColor(Color.WHITE);
                    g.drawPolyline(new int[] { 8, 11, 16 }, new int[] { 12, 15, 9 }, 3);
                    break;
                }
                case "doc":
                    g.drawRoundRect(5, 3, 14, 18, 3, 3);
                    g.drawLine(8, 9, 16, 9);
                    g.drawLine(8, 13, 16, 13);
                    g.drawLine(8, 17, 13, 17);
                    break;
                case "list":
                    for (int i = 0; i < 3; i++) {
                        g.fillOval(3, 4 + i * 7, 3, 3);
                        g.drawLine(9, 5 + i * 7, 21, 5 + i * 7);
                    }
                    break;
                case "home": {
                    Area a = new Area(poly(2, 12, 12, 3, 22, 12, 19, 12, 19, 21, 5, 21, 5, 12));
                    a.subtract(new Area(new Rectangle2D.Double(10, 14, 4, 7)));
                    g.fill(a);
                    break;
                }
                case "chart":
                    g.fillRoundRect(4, 12, 4, 9, 1, 1);
                    g.fillRoundRect(10, 5, 4, 16, 1, 1);
                    g.fillRoundRect(16, 9, 4, 12, 1, 1);
                    break;
                case "exit":
                    g.drawPolyline(new int[] { 10, 4, 4, 10 }, new int[] { 4, 4, 20, 20 }, 4);
                    g.drawLine(9, 12, 21, 12);
                    g.drawPolyline(new int[] { 17, 21, 17 }, new int[] { 8, 12, 16 }, 3);
                    break;
                case "user":
                    g.fillOval(8, 3, 8, 8);
                    g.fill(new Arc2D.Double(4, 13, 16, 18, 0, 180, Arc2D.PIE));
                    break;
                case "lock":
                    g.fillRoundRect(5, 11, 14, 10, 3, 3);
                    g.drawArc(7, 3, 10, 16, 0, 180);
                    break;
                case "back":
                    g.drawPolyline(new int[] { 11, 4, 11 }, new int[] { 5, 12, 19 }, 3);
                    g.drawLine(4, 12, 20, 12);
                    break;
                case "cross":
                    g.drawLine(6, 6, 18, 18);
                    g.drawLine(18, 6, 6, 18);
                    break;
                case "send":
                    g.fill(poly(2, 3, 22, 12, 2, 21, 6, 12));
                    break;
                case "save":
                    g.drawRoundRect(4, 4, 16, 16, 3, 3);
                    g.fillRect(8, 4, 8, 5);
                    g.drawRect(8, 13, 8, 7);
                    break;
                case "print":
                    g.drawRect(7, 3, 10, 5);
                    g.drawRoundRect(3, 8, 18, 9, 3, 3);
                    g.drawRect(7, 14, 10, 7);
                    break;
                case "check":
                    g.drawPolyline(new int[] { 4, 10, 20 }, new int[] { 12, 18, 6 }, 3);
                    break;
                case "checkc":
                    g.drawOval(3, 3, 18, 18);
                    g.drawPolyline(new int[] { 8, 11, 16 }, new int[] { 12, 15, 9 }, 3);
                    break;
                case "trash":
                    g.drawLine(4, 6, 20, 6);
                    g.drawRect(6, 8, 12, 13);
                    g.drawRect(9, 3, 6, 3);
                    g.drawLine(10, 11, 10, 18);
                    g.drawLine(14, 11, 14, 18);
                    break;
                case "light":
                    g.drawLine(7, 22, 7, 5);
                    g.drawLine(7, 5, 16, 5);
                    g.fill(poly(13, 5, 20, 5, 19, 9, 14, 9));
                    g.drawLine(17, 12, 17, 15);
                    g.drawLine(13, 12, 12, 14);
                    g.drawLine(21, 12, 22, 14);
                    break;
                case "road":
                    g.draw(poly(8, 3, 16, 3, 21, 21, 3, 21));
                    g.drawLine(12, 6, 12, 9);
                    g.drawLine(12, 12, 12, 15);
                    g.drawLine(12, 18, 12, 20);
                    break;
                case "drop": {
                    Path2D.Double d = new Path2D.Double();
                    d.moveTo(12, 3);
                    d.curveTo(12, 3, 19, 11, 19, 15);
                    d.curveTo(19, 19, 16, 21, 12, 21);
                    d.curveTo(8, 21, 5, 19, 5, 15);
                    d.curveTo(5, 11, 12, 3, 12, 3);
                    d.closePath();
                    g.fill(d);
                    break;
                }
                case "news":
                    g.drawRoundRect(4, 4, 16, 16, 3, 3);
                    g.fillRect(7, 8, 5, 5);
                    g.drawLine(14, 9, 17, 9);
                    g.drawLine(14, 13, 17, 13);
                    g.drawLine(7, 17, 17, 17);
                    break;
                case "alert":
                    g.draw(poly(12, 3, 22, 20, 2, 20));
                    g.drawLine(12, 9, 12, 14);
                    g.fillOval(11, 16, 2, 2);
                    break;
                case "plus":
                    g.drawLine(12, 5, 12, 19);
                    g.drawLine(5, 12, 19, 12);
                    break;
                case "edit":
                    g.fill(poly(16, 3, 21, 8, 8, 21, 3, 21, 3, 16));
                    break;
                case "eye":
                    g.drawOval(2, 6, 20, 12);
                    g.fillOval(9, 9, 6, 6);
                    break;
                case "eyeoff":
                    g.drawOval(2, 6, 20, 12);
                    g.fillOval(9, 9, 6, 6);
                    g.drawLine(4, 21, 20, 3);
                    break;
                case "dots":
                    g.fillOval(3, 10, 4, 4);
                    g.fillOval(10, 10, 4, 4);
                    g.fillOval(17, 10, 4, 4);
                    break;
                case "phone":
                    g.drawRoundRect(7, 2, 10, 20, 3, 3);
                    g.fillOval(11, 17, 2, 2);
                    break;
                case "pin":
                    g.fill(poly(7, 11, 17, 11, 12, 22));
                    g.fillOval(6, 2, 12, 12);
                    break;
                case "search":
                    g.drawOval(4, 4, 12, 12);
                    g.drawLine(14, 14, 21, 21);
                    break;
                case "clock":
                    g.drawOval(3, 3, 18, 18);
                    g.drawLine(12, 7, 12, 12);
                    g.drawLine(12, 12, 16, 14);
                    break;
                case "sync":
                    g.drawArc(4, 4, 16, 16, 40, 270);
                    g.fill(poly(20, 3, 20, 10, 13, 8));
                    break;
                default:
                    break;
            }
        }
    }

    // ================= Stage: fade transitions + toast =================
    // The fade + toast are painted by a JLayer on top of the whole window. Painting them
    // inside the panel itself (the old approach) made them flicker, because the animated
    // background repaints on its own and wiped the overlay every frame.
    static class Stage extends JPanel {
        BufferedImage old;
        float a;
        String toast;
        boolean err;
        float ta;
        Timer fade, tIn, tWait, tOut;
        final JLayer<JPanel> layer;

        Stage() {
            super(new BorderLayout());
            layer = new JLayer<JPanel>(this, new LayerUI<JPanel>() {
                @Override
                public void paint(Graphics g, JComponent c) {
                    super.paint(g, c);
                    paintOverlay(g, c.getWidth());
                }
            });
        }

        void swap(JPanel np) {
            BufferedImage img = null;
            if (getComponentCount() > 0 && getWidth() > 0 && getHeight() > 0) {
                img = new BufferedImage(getWidth(), getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                paint(g);
                if (old != null && a > 0) { // a fade is still running: keep what the user currently sees
                    g.setComposite(AlphaComposite.SrcOver.derive(Math.min(1f, a)));
                    g.drawImage(old, 0, 0, null);
                }
                g.dispose();
            }
            if (fade != null)
                fade.stop();
            removeAll();
            add(np, BorderLayout.CENTER);
            validate();
            if (img != null) {
                old = img;
                a = 1;
                layer.repaint();
                fade = anim(320, t -> {
                    a = (float) (1 - easeIO(t));
                    layer.repaint();
                }, () -> {
                    old = null;
                    layer.repaint();
                });
            } else {
                old = null;
                repaint();
            }
        }

        void toast(String m, boolean isErr) {
            for (Timer t : new Timer[] { tIn, tWait, tOut })
                if (t != null)
                    t.stop();
            toast = m;
            err = isErr;
            ta = 0;
            tIn = anim(250, t -> {
                ta = (float) ease(t);
                layer.repaint();
            }, () -> {
                tWait = new Timer(1900, e -> tOut = anim(300, t -> {
                    ta = (float) (1 - t);
                    layer.repaint();
                }, () -> {
                    toast = null;
                    layer.repaint();
                }));
                tWait.setRepeats(false);
                tWait.start();
            });
        }

        void paintOverlay(Graphics g, int width) {
            Graphics2D g2 = aa(g);
            if (old != null && a > 0) {
                g2.setComposite(AlphaComposite.SrcOver.derive(Math.min(1f, a)));
                g2.drawImage(old, 0, 0, null);
                g2.setComposite(AlphaComposite.SrcOver);
            }
            if (toast != null && ta > 0) {
                g2.setFont(f(B, 14));
                int w = g2.getFontMetrics().stringWidth(toast) + 72, h = 46, x = (width - w) / 2,
                        y = (int) (16 + 10 * ta);
                g2.setComposite(AlphaComposite.SrcOver.derive(Math.min(1f, ta)));
                shadow(g2, x, y, w, h, 24, 14);
                g2.setColor(err ? RED : DEEP);
                g2.fillRoundRect(x, y, w, h, 24, 24);
                new Ico(err ? "cross" : "checkc", 20, Color.WHITE).paintIcon(this, g2, x + 18, y + 13);
                text(g2, toast, x + 50, y + 29, f(B, 14), Color.WHITE);
            }
            g2.dispose();
        }
    }

    // ================= Animated background scene =================
    // Static layers (sky, houses, ground) are rendered once per size into images;
    // only the drifting clouds are drawn every frame, which keeps animation smooth.
    static class Scene extends JPanel {
        final boolean sky;
        double t;
        final Timer tm;
        BufferedImage back, front;

        Scene(boolean sky) {
            super(new BorderLayout());
            this.sky = sky;
            tm = new Timer(33, e -> {
                t += 0.033;
                repaint();
            });
        }

        @Override
        public void addNotify() {
            super.addNotify();
            tm.start();
        }

        @Override
        public void removeNotify() {
            tm.stop();
            super.removeNotify();
        }

        void houses(Graphics2D g, int w, int base, Color body, Color roof, int seed, double sc) {
            Random r = new Random(seed);
            int x = -20;
            while (x < w) {
                int hw = (int) ((40 + r.nextInt(40)) * sc), h = (int) ((30 + r.nextInt(40)) * sc);
                g.setColor(body);
                g.fillRect(x, base - h, hw, h);
                g.setColor(roof);
                g.fillPolygon(new int[] { x - 4, x + hw / 2, x + hw + 4 },
                        new int[] { base - h, base - h - (int) (hw * .4), base - h }, 3);
                g.setColor(new Color(255, 222, 130, 175));
                g.fillRect(x + hw / 4, base - h + h / 4, hw / 6 + 2, h / 5);
                g.fillRect(x + hw * 5 / 8, base - h + h / 4, hw / 6 + 2, h / 5);
                x += hw + r.nextInt(14) + 4;
            }
        }

        void rebuild(int w, int h) {
            back = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D raw = back.createGraphics();
            Graphics2D g2 = aa(raw);
            g2.setPaint(new GradientPaint(0, 0, new Color(0xCADFFA), 0, h, Color.WHITE));
            g2.fillRect(0, 0, w, h);
            g2.setColor(new Color(255, 225, 140, 70));
            g2.fillOval(w - 230, -90, 320, 320);
            g2.dispose();
            raw.dispose();

            front = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            raw = front.createGraphics();
            g2 = aa(raw);
            if (sky) {
                houses(g2, w, h - 34, new Color(0xC5D6F1), new Color(0xA9C0E6), 7, 1.0);
                houses(g2, w, h - 16, new Color(0x8FAEDD), new Color(0x6F92CC), 3, 0.85);
            }
            g2.setColor(NAVY);
            g2.fillRect(0, h - 14, w, 14);
            g2.setColor(GOLD);
            g2.fillRect(0, h - 17, w, 3);
            g2.dispose();
            raw.dispose();
        }

        @Override
        protected void paintComponent(Graphics g) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0)
                return;
            if (back == null || back.getWidth() != w || back.getHeight() != h)
                rebuild(w, h);
            Graphics2D g2 = aa(g);
            g2.drawImage(back, 0, 0, null);
            g2.setColor(new Color(255, 255, 255, 200));
            for (int i = 0; i < 4; i++) {
                double x = ((t * 14 + i * w / 4.0) % (w + 240)) - 120;
                int y = 40 + (i * 47) % 130;
                g2.fillOval((int) x, y, 90, 28);
                g2.fillOval((int) x + 20, y - 12, 50, 30);
                g2.fillOval((int) x + 50, y - 4, 60, 26);
            }
            g2.drawImage(front, 0, 0, null);
            g2.dispose();
        }
    }

    // ================= Logo (house + community) =================
    static class Logo extends JComponent {
        Logo(int s) {
            setPreferredSize(new Dimension(s, s));
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            double k = getWidth() / 110.0;
            g2.scale(k, k);
            double bob = Math.sin(System.currentTimeMillis() / 450.0) * 2;
            g2.setColor(NAVY);
            g2.fill(poly(2, 54, 55, 6, 108, 54, 96, 54, 55, 20, 14, 54));
            g2.fillRoundRect(16, 52, 78, 52, 8, 8);
            g2.setColor(GOLD);
            g2.fillOval(46, 30, 18, 18);
            g2.setColor(new Color(0xEAF2FF));
            g2.fillRoundRect(23, 59, 64, 38, 6, 6);
            Color[] cs = { BLUE, GOLD, BLUE };
            int[] xs = { 37, 55, 73 };
            for (int i = 0; i < 3; i++) {
                double dy = i == 1 ? bob : 0;
                g2.setColor(cs[i]);
                g2.fill(new Ellipse2D.Double(xs[i] - 6, 64 + dy - (i == 1 ? 3 : 0), 12, 12));
                g2.fill(new Arc2D.Double(xs[i] - 10, 78 + dy - (i == 1 ? 3 : 0), 20, 26, 0, 180, Arc2D.PIE));
            }
            g2.dispose();
        }
    }

    // ================= Interactive components =================
    static abstract class Hov extends JButton {
        float h;
        Timer tm;

        Hov(String t) {
            super(t);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                public void mouseEntered(MouseEvent e) {
                    to(1);
                }

                public void mouseExited(MouseEvent e) {
                    to(0);
                }
            });
        }

        void to(float tgt) {
            if (tm != null)
                tm.stop();
            float from = h;
            tm = anim(160, t -> {
                h = (float) (from + (tgt - from) * t);
                repaint();
            }, null);
        }
    }

    static class Btn extends Hov {
        final Color bg;

        Btn(String t, String icon, Color bg, Color fg) {
            super(t);
            this.bg = bg;
            setForeground(fg);
            setFont(f(B, 14));
            if (icon != null) {
                setIcon(new Ico(icon, 18, fg));
                setIconTextGap(8);
            }
            setPreferredSize(new Dimension(170, 42));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            if (!isEnabled())
                g2.setComposite(AlphaComposite.SrcOver.derive(0.45f));
            Color c = lerp(bg, Color.WHITE, 0.18f * h);
            if (getModel().isPressed())
                c = c.darker();
            g2.setColor(new Color(0, 0, 0, (int) (35 * h)));
            g2.fillRoundRect(0, 3, getWidth(), getHeight() - 3, 12, 12);
            g2.setColor(c);
            g2.fillRoundRect(0, 0, getWidth(), getHeight() - 3, 12, 12);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static Btn primary(String t, String ic) {
        return new Btn(t, ic, NAVY, Color.WHITE);
    }

    static Btn secondary(String t, String ic) {
        return new Btn(t, ic, new Color(0xD9DEE8), INK);
    }

    static class Tile extends Hov {
        final String ic, title, sub;

        Tile(String ic, String title, String sub) {
            super("");
            this.ic = ic;
            this.title = title;
            this.sub = sub;
            setPreferredSize(new Dimension(212, 176));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), hh = getHeight(), lift = (int) (8 * h), y = 12 - lift, ch = hh - 32, cx = w / 2;
            shadow(g2, 6, y, w - 12, ch, 22, (int) (6 + 5 * h));
            g2.setColor(Color.WHITE);
            g2.fillRoundRect(6, y, w - 12, ch, 22, 22);
            g2.setColor(lerp(LINE, GOLD, h));
            g2.setStroke(new BasicStroke(1.5f + h));
            g2.drawRoundRect(6, y, w - 12, ch, 22, 22);
            g2.setColor(lerp(SOFT, NAVY, h));
            g2.fill(new Ellipse2D.Double(cx - 32, y + 20, 64, 64));
            new Ico(ic, 34, lerp(NAVY, Color.WHITE, h)).paintIcon(this, g2, cx - 17, y + 35);
            ctext(g2, title, cx, y + 108, f(B, 16), INK);
            ctext(g2, sub, cx, y + 128, f(P, 12), MUTED);
            g2.setColor(GOLD);
            int bw = (int) (70 * h);
            g2.fillRoundRect(cx - bw / 2, y + ch - 6, bw, 4, 4, 4);
            g2.dispose();
        }
    }

    static class Nav extends Hov {
        final boolean on;

        Nav(String t, String ic, boolean on) {
            super(t);
            this.on = on;
            setIcon(new Ico(ic, 20, on ? DEEP : Color.WHITE));
            setForeground(on ? DEEP : Color.WHITE);
            setFont(f(B, 14));
            setIconTextGap(10);
            setHorizontalAlignment(SwingConstants.LEFT);
            setBorder(new EmptyBorder(0, 16, 0, 10));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
            setPreferredSize(new Dimension(180, 44));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            g2.setColor(on ? GOLD : new Color(255, 255, 255, (int) (38 * h)));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static class Chip extends JToggleButton {
        final String ic;
        boolean over;
        Color onC = NAVY;

        Chip color(Color c) {
            onC = c;
            return this;
        }

        Chip(String text, String ic) {
            super(text);
            this.ic = ic;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(112, 42));
            addMouseListener(new MouseAdapter() {
                public void mouseEntered(MouseEvent e) {
                    over = true;
                    repaint();
                }

                public void mouseExited(MouseEvent e) {
                    over = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            boolean on = isSelected();
            if (!isEnabled())
                g2.setComposite(AlphaComposite.SrcOver.derive(0.45f));
            g2.setColor(on ? onC : over ? SOFT : Color.WHITE);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
            if (!on) {
                g2.setColor(LINE);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
            }
            g2.setFont(f(B, 12));
            int tw = g2.getFontMetrics().stringWidth(getText());
            if (ic == null) {
                text(g2, getText(), (getWidth() - tw) / 2, getHeight() / 2 + 4, f(B, 12), on ? Color.WHITE : INK);
            } else {
                int x = (getWidth() - (tw + 22)) / 2;
                new Ico(ic, 16, on ? Color.WHITE : NAVY).paintIcon(this, g2, x, (getHeight() - 16) / 2);
                text(g2, getText(), x + 22, getHeight() / 2 + 4, f(B, 12), on ? Color.WHITE : INK);
            }
            g2.dispose();
        }
    }

    // ================= Community update widgets =================
    static class Pill extends JComponent {
        final String t, ic;
        final Color c;

        Pill(String t, String ic, Color c) {
            this.t = t;
            this.ic = ic;
            this.c = c;
            Dimension d = new Dimension(getFontMetrics(f(B, 12)).stringWidth(t) + 46, 28);
            setPreferredSize(d);
            setMaximumSize(d);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            Color dark = c.equals(GOLD) ? new Color(0xB27F00) : c;
            int h = Math.min(getHeight(), 26), y = (getHeight() - h) / 2;
            g2.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 38));
            g2.fillRoundRect(0, y, getWidth(), h, h, h);
            new Ico(ic, 14, dark).paintIcon(this, g2, 10, y + (h - 14) / 2);
            text(g2, t, 30, y + 17, f(B, 12), dark);
            g2.dispose();
        }
    }

    static class UCard extends JPanel {
        final Color ac;

        UCard(Color ac) {
            this.ac = ac;
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setBorder(new EmptyBorder(16, 26, 24, 20));
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            shadow(g2, 4, 2, w - 8, h - 10, 18, 8);
            g2.setColor(Color.WHITE);
            g2.fillRoundRect(4, 2, w - 8, h - 10, 18, 18);
            g2.clip(new RoundRectangle2D.Double(4, 2, w - 8, h - 10, 18, 18));
            g2.setColor(ac);
            g2.fillRect(4, 2, 7, h - 10);
            g2.dispose();
        }
    }

    // ================= Panels =================
    static class Card extends JPanel {
        Card() {
            setOpaque(false);
            setBorder(new EmptyBorder(24, 30, 28, 30));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            shadow(g2, 8, 6, getWidth() - 16, getHeight() - 20, 24, 9);
            g2.setColor(Color.WHITE);
            g2.fillRoundRect(8, 6, getWidth() - 16, getHeight() - 20, 24, 24);
            g2.dispose();
        }
    }

    static class Banner extends JPanel {
        final String title, icon;

        Banner(String icon, String title) {
            this.icon = icon;
            this.title = title;
            setPreferredSize(new Dimension(10, 68));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            g2.setPaint(new GradientPaint(0, 0, DEEP, getWidth(), 0, BLUE));
            g2.fillRect(0, 0, getWidth(), getHeight());
            g2.setColor(GOLD);
            g2.fillRect(0, getHeight() - 3, getWidth(), 3);
            g2.fill(new Ellipse2D.Double(20, 15, 38, 38));
            new Ico(icon, 22, DEEP).paintIcon(this, g2, 28, 23);
            text(g2, title, 74, 43, f(B, 21), Color.WHITE);
            g2.dispose();
        }
    }

    static class RoundB extends AbstractBorder {
        final Color c;

        RoundB(Color c) {
            this.c = c;
        }

        @Override
        public void paintBorder(Component cm, Graphics g, int x, int y, int w, int h) {
            Graphics2D g2 = aa(g);
            g2.setColor(c);
            g2.setStroke(new BasicStroke(1.5f));
            g2.drawRoundRect(x, y, w - 1, h - 1, 12, 12);
            g2.dispose();
        }

        @Override
        public Insets getBorderInsets(Component c) {
            return new Insets(7, 10, 7, 10);
        }
    }

    static void focusRing(JComponent target, JComponent... watched) {
        for (JComponent w : watched)
            w.addFocusListener(new FocusAdapter() {
                public void focusGained(FocusEvent e) {
                    target.setBorder(new RoundB(BLUE));
                    target.repaint();
                }

                public void focusLost(FocusEvent e) {
                    target.setBorder(new RoundB(LINE));
                    target.repaint();
                }
            });
    }

    static JTextField textField() {
        JTextField tf = new JTextField();
        tf.setFont(f(P, 14));
        tf.setBorder(new RoundB(LINE));
        focusRing(tf, tf);
        return tf;
    }

    static JPanel iconField(String icon, JTextComponent tf) {
        JPanel p = new JPanel(new BorderLayout(6, 0));
        p.setBackground(Color.WHITE);
        p.setBorder(new RoundB(LINE));
        tf.setBorder(new EmptyBorder(2, 0, 2, 0));
        tf.setFont(f(P, 14));
        tf.setOpaque(false);
        JLabel il = new JLabel(new Ico(icon, 18, MUTED));
        p.add(il, BorderLayout.WEST);
        p.add(tf);
        focusRing(p, tf);
        return p;
    }

    static JScrollPane area(JTextArea a, int rows) {
        a.setRows(rows);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setFont(f(P, 14));
        a.setBorder(new EmptyBorder(4, 2, 4, 2));
        JScrollPane sp = new JScrollPane(a);
        sp.setBorder(new RoundB(LINE));
        focusRing(sp, a);
        return sp;
    }

    static String today() {
        return new SimpleDateFormat("MMM. d, yyyy", Locale.ENGLISH).format(new Date());
    }

    static String statusHelp(String st) {
        switch (st) {
            case "Pending":
                return "Received. Waiting for the barangay to review the report.";
            case "In Progress":
                return "Being handled. The barangay is working on this concern.";
            case "Resolved":
                return "Done. The barangay has resolved this concern.";
            default:
                return "Cancelled by the resident. No further action will be taken.";
        }
    }

    static String statusIcon(String st) {
        switch (st) {
            case "Pending":
                return "clock";
            case "In Progress":
                return "sync";
            case "Resolved":
                return "checkc";
            default:
                return "cross";
        }
    }

    /** Eye button inside a password field: click to show / hide the typed password. */
    static JPanel passField(JPasswordField pf, boolean withText) {
        JPanel p = iconField("lock", pf);
        char echo = pf.getEchoChar();
        JToggleButton eye = new JToggleButton(withText ? "Show" : "", new Ico("eye", 20, MUTED));
        eye.setSelectedIcon(new Ico("eyeoff", 20, NAVY));
        eye.setFont(f(B, 12));
        eye.setForeground(NAVY);
        eye.setIconTextGap(5);
        eye.setBorder(new EmptyBorder(0, 2, 0, 2));
        eye.setMargin(new Insets(0, 0, 0, 0));
        eye.setContentAreaFilled(false);
        eye.setBorderPainted(false);
        eye.setFocusPainted(false);
        eye.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        eye.setPreferredSize(new Dimension(withText ? 86 : 32, 28));
        eye.setToolTipText("Show password");
        eye.addActionListener(e -> {
            boolean on = eye.isSelected();
            pf.setEchoChar(on ? (char) 0 : echo);
            eye.setToolTipText(on ? "Hide password" : "Show password");
            if (withText)
                eye.setText(on ? "Hide" : "Show");
        });
        p.add(eye, BorderLayout.EAST);
        return p;
    }

    static void onType(JTextComponent c, Runnable r) {
        c.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                r.run();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                r.run();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                r.run();
            }
        });
    }

    /** Table row filter: free-text search over the first four columns + status in column 4. */
    static RowFilter<DefaultTableModel, Integer> rowFilter(String query, String status) {
        String q = query.trim().toLowerCase();
        return new RowFilter<DefaultTableModel, Integer>() {
            @Override
            public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> en) {
                boolean okS = status.equals("All") || en.getStringValue(4).equals(status);
                boolean okQ = q.isEmpty();
                for (int i = 0; i < 4 && !okQ; i++)
                    okQ = en.getStringValue(i).toLowerCase().contains(q);
                return okS && okQ;
            }
        };
    }

    static final String[] FILTERS = { "All", "Pending", "In Progress", "Resolved", "Cancelled" };
    static final String[] FILTER_ICONS = { "list", "clock", "sync", "checkc", "cross" };

    /** Row of status filter chips that show how many reports are in each status. */
    static JPanel statusFilter(List<Report> src, String[] cur, Runnable onChange, Chip[] chips, boolean compact) {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        bar.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        for (int i = 0; i < FILTERS.length; i++) {
            String nm = FILTERS[i];
            Chip ch = new Chip(nm, compact ? null : FILTER_ICONS[i]);
            ch.setPreferredSize(new Dimension(compact ? (i == 0 ? 74 : 112) : (i == 0 ? 92 : 130), 38));
            ch.setSelected(i == 0);
            ch.addActionListener(e -> {
                cur[0] = nm;
                onChange.run();
            });
            g.add(ch);
            bar.add(ch);
            chips[i] = ch;
        }
        refreshCounts(src, chips);
        return bar;
    }

    static void refreshCounts(List<Report> src, Chip[] chips) {
        for (int i = 0; i < FILTERS.length; i++) {
            int n = 0;
            for (Report r : src)
                if (i == 0 || r.status.equals(FILTERS[i]))
                    n++;
            chips[i].setText(FILTERS[i] + " (" + n + ")");
        }
    }

    static String chk(boolean ok, String t) {
        return ok ? "<font color='#1B6B30'>\u2713 " + t + "</font>" : "<font color='#8A93A6'>\u25CB " + t + "</font>";
    }

    static String newCode() {
        return String.format("%06d", new Random().nextInt(1000000));
    }

    static final String[] PUROKS = { "Select your purok", "P-1", "P-2", "P-3", "P-4", "P-5", "P-6" };

    static JLabel lbl(String icon, String text) {
        JLabel l = L(text, B, 13, INK);
        l.setIcon(new Ico(icon, 16, NAVY));
        l.setIconTextGap(8);
        return l;
    }

    static JPanel plain() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(BG);
        return p;
    }

    /** Top-left "back" bar used on screens that have no sidebar. */
    static JPanel backBar(Btn b) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 6));
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(14, 18, 0, 0));
        p.add(b);
        return p;
    }

    /** Text-style button (e.g. "Sign up"). */
    static JButton link(String t) {
        JButton b = new JButton(t);
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setFont(f(B, 13));
        b.setForeground(BLUE);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addMouseListener(new MouseAdapter() {
            public void mouseEntered(MouseEvent e) {
                b.setForeground(NAVY);
            }

            public void mouseExited(MouseEvent e) {
                b.setForeground(BLUE);
            }
        });
        return b;
    }

    /** Label above a field, sized to a fixed width. */
    static JPanel group(String icon, String label, JComponent field, int w) {
        JPanel g = new JPanel(new BorderLayout(0, 4));
        g.setOpaque(false);
        field.setPreferredSize(new Dimension(w, 44));
        g.add(lbl(icon, label), BorderLayout.NORTH);
        g.add(field);
        g.setMaximumSize(new Dimension(w, 76));
        g.setPreferredSize(new Dimension(w, 76));
        return g;
    }

    static JPanel flow(int align, int gap, JComponent... cs) {
        JPanel p = new JPanel(new FlowLayout(align, gap, 6));
        p.setOpaque(false);
        for (JComponent c : cs)
            p.add(c);
        return p;
    }

    // ================= Tables =================
    static Color[] pill(String s) {
        switch (s) {
            case "Pending":
                return new Color[] { new Color(0xFFE9A6), new Color(0x8A5A00) };
            case "In Progress":
                return new Color[] { new Color(0xC9DCFA), NAVY };
            case "Cancelled":
                return new Color[] { new Color(0xE3E6EC), new Color(0x5A6275) };
            default:
                return new Color[] { new Color(0xC4EFCB), new Color(0x1B6B30) };
        }
    }

    static class Cell extends DefaultTableCellRenderer {
        final int mode;
        Color rowBg = Color.WHITE;
        String st = "";

        Cell(int mode) {
            this.mode = mode;
            setOpaque(mode != 2);
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, false, r, c);
            rowBg = sel ? new Color(0xCFE0FA) : r % 2 == 0 ? Color.WHITE : new Color(0xF4F8FE);
            st = String.valueOf(v);
            setBackground(rowBg);
            setForeground(mode == 2 ? pill(st)[1] : INK);
            setFont(f(mode == 2 ? B : P, 13));
            setHorizontalAlignment(mode == 1 ? LEFT : CENTER);
            setIcon(mode == 1 ? new Ico(iconFor(st), 16, NAVY) : null);
            setIconTextGap(8);
            setBorder(new EmptyBorder(0, 14, 0, 14));
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (mode == 2) {
                Graphics2D g2 = aa(g);
                g2.setColor(rowBg);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(pill(st)[0]);
                int ph = getHeight() - 14;
                g2.fillRoundRect(12, 7, getWidth() - 24, ph, ph, ph);
                g2.dispose();
            }
            super.paintComponent(g);
        }
    }

    static JTable table(DefaultTableModel m, int typeCol, int statusCol) {
        JTable t = new JTable(m) {
            public boolean isCellEditable(int r, int c) {
                return false;
            }
        };
        t.setRowHeight(42);
        t.setShowGrid(false);
        t.setIntercellSpacing(new Dimension(0, 0));
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.setDefaultRenderer(Object.class, new Cell(0));
        t.getColumnModel().getColumn(typeCol).setCellRenderer(new Cell(1));
        t.getColumnModel().getColumn(statusCol).setCellRenderer(new Cell(2));
        JTableHeader hd = t.getTableHeader();
        hd.setReorderingAllowed(false);
        hd.setPreferredSize(new Dimension(10, 40));
        hd.setDefaultRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable tb, Object v, boolean s, boolean fc, int r, int c) {
                super.getTableCellRendererComponent(tb, v, false, false, r, c);
                setBackground(NAVY);
                setForeground(Color.WHITE);
                setFont(f(B, 13));
                setHorizontalAlignment(CENTER);
                setBorder(new EmptyBorder(0, 8, 0, 8));
                return this;
            }
        });
        return t;
    }

    static JScrollPane tableScroll(JTable t) {
        JScrollPane sp = new JScrollPane(t);
        sp.setBorder(new LineBorder(LINE, 1, true));
        sp.getViewport().setBackground(Color.WHITE);
        return sp;
    }

    // ================= Animated data widgets =================
    static class StatCard extends JPanel {
        final String ic, label;
        final int val;
        final Color ac;
        double p;

        StatCard(String ic, String label, int val, Color ac) {
            this.ic = ic;
            this.label = label;
            this.val = val;
            this.ac = ac;
            setOpaque(false);
            setPreferredSize(new Dimension(168, 94));
        }

        @Override
        public void addNotify() {
            super.addNotify();
            later(220, () -> anim(900, t -> {
                p = ease(t);
                repaint();
            }, null));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            shadow(g2, 4, 2, getWidth() - 8, getHeight() - 12, 18, 9);
            g2.setColor(Color.WHITE);
            g2.fillRoundRect(4, 2, getWidth() - 8, getHeight() - 12, 18, 18);
            g2.setColor(new Color(ac.getRed(), ac.getGreen(), ac.getBlue(), 45));
            g2.fill(new Ellipse2D.Double(16, 16, 40, 40));
            new Ico(ic, 22, ac.equals(GOLD) ? new Color(0xB27F00) : ac).paintIcon(this, g2, 25, 25);
            text(g2, String.valueOf((int) Math.round(val * p)), 68, 42, f(B, 28), INK);
            text(g2, label, 68, 60, f(P, 12), MUTED);
            g2.dispose();
        }
    }

    static class Stepper extends JComponent {
        double prog;
        Timer tm;

        Stepper(int s) {
            prog = s;
            setPreferredSize(new Dimension(10, 84));
        }

        void set(int s) {
            if (tm != null)
                tm.stop();
            double from = prog;
            tm = anim(450, t -> {
                prog = from + (s - from) * ease(t);
                repaint();
            }, null);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), pad = 90, y = 26;
            int[] xs = { pad, w / 2, w - pad };
            g2.setStroke(new BasicStroke(6, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(LINE);
            g2.drawLine(xs[0], y, xs[2], y);
            g2.setColor(BLUE);
            g2.drawLine(xs[0], y, (int) (xs[0] + (xs[2] - xs[0]) * prog / 2.0), y);
            String[] ics = { "clock", "sync", "check" };
            for (int i = 0; i < 3; i++) {
                boolean done = i <= prog + 0.05;
                g2.setColor(Color.WHITE);
                g2.fill(new Ellipse2D.Double(xs[i] - 18, y - 18, 36, 36));
                g2.setColor(done ? STATUS_COLORS[i] : LINE);
                g2.fill(new Ellipse2D.Double(xs[i] - 15, y - 15, 30, 30));
                new Ico(ics[i], 18, done ? Color.WHITE : MUTED).paintIcon(this, g2, xs[i] - 9, y - 9);
                ctext(g2, STATUSES[i], xs[i], y + 40, f(done ? B : P, 12), done ? INK : MUTED);
            }
            g2.dispose();
        }
    }

    static class SummaryView extends JComponent {
        final int total;
        final int[] st, tv;
        double p;

        SummaryView(int total, int[] st, int[] tv) {
            this.total = total;
            this.st = st;
            this.tv = tv;
            setPreferredSize(new Dimension(720, 330));
        }

        @Override
        public void addNotify() {
            super.addNotify();
            later(220, () -> anim(1100, t -> {
                p = ease(t);
                repaint();
            }, null));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight(), lw = (int) (w * 0.44), gap = 18, rw = w - lw - gap;
            // --- left card: total + donut
            shadow(g2, 6, 4, lw - 12, h - 14, 20, 9);
            g2.setColor(Color.WHITE);
            g2.fillRoundRect(6, 4, lw - 12, h - 14, 20, 20);
            text(g2, "Total Reports", 26, 40, f(B, 16), INK);
            int d = 150, dx = 26, dy = 66;
            g2.setStroke(new BasicStroke(22, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g2.setColor(SOFT);
            g2.draw(new Ellipse2D.Double(dx + 11, dy + 11, d - 22, d - 22));
            double start = 90;
            for (int i = 0; i < 3 && total > 0; i++) {
                double sweep = -360.0 * st[i] / total * p;
                g2.setColor(STATUS_COLORS[i]);
                g2.draw(new Arc2D.Double(dx + 11, dy + 11, d - 22, d - 22, start, sweep, Arc2D.OPEN));
                start += sweep;
            }
            ctext(g2, String.valueOf((int) Math.round(total * p)), dx + d / 2, dy + d / 2 + 10, f(B, 34), NAVY);
            ctext(g2, "reports", dx + d / 2, dy + d / 2 + 30, f(P, 12), MUTED);
            for (int i = 0; i < 3; i++) {
                int ly = 96 + i * 38, lx = dx + d + 26;
                g2.setColor(STATUS_COLORS[i]);
                g2.fill(new Ellipse2D.Double(lx, ly - 10, 12, 12));
                text(g2, STATUSES[i], lx + 20, ly, f(P, 13), INK);
                String n = String.valueOf((int) Math.round(st[i] * p));
                g2.setFont(f(B, 14));
                text(g2, n, lw - 28 - g2.getFontMetrics().stringWidth(n), ly, f(B, 14), INK);
            }
            // --- right card: by concern type
            int rx = lw + gap;
            shadow(g2, rx, 4, rw - 6, h - 14, 20, 9);
            g2.setColor(Color.WHITE);
            g2.fillRoundRect(rx, 4, rw - 6, h - 14, 20, 20);
            text(g2, "Concern Type Summary", rx + 24, 40, f(B, 16), INK);
            int max = 1;
            for (int v : tv)
                max = Math.max(max, v);
            int bx = rx + 170, bw = rw - 170 - 70;
            for (int i = 0; i < TYPES.length; i++) {
                int y = 72 + i * 46;
                new Ico(iconFor(TYPES[i]), 20, NAVY).paintIcon(this, g2, rx + 24, y - 2);
                text(g2, TYPES[i], rx + 54, y + 14, f(P, 14), INK);
                g2.setColor(SOFT);
                g2.fillRoundRect(bx, y + 2, bw, 14, 14, 14);
                g2.setPaint(new GradientPaint(bx, 0, BLUE, bx + bw, 0, NAVY));
                g2.fillRoundRect(bx, y + 2, Math.max(0, (int) (bw * tv[i] / (double) max * p)), 14, 14, 14);
                text(g2, String.valueOf((int) Math.round(tv[i] * p)), bx + bw + 16, y + 15, f(B, 14), INK);
            }
            g2.dispose();
        }
    }

    static class CheckAnim extends JComponent {
        double p;

        CheckAnim() {
            setPreferredSize(new Dimension(150, 150));
        }

        @Override
        public void addNotify() {
            super.addNotify();
            later(220, () -> anim(1300, t -> {
                p = t;
                repaint();
            }, null));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            double c = 75, r = 48 * ease(Math.min(1, p / 0.35));
            g2.setColor(GREEN);
            g2.fill(new Ellipse2D.Double(c - r, c - r, 2 * r, 2 * r));
            double rp = Math.max(0, (p - 0.35) / 0.65);
            if (rp > 0) {
                g2.setColor(new Color(46, 168, 79, (int) (130 * (1 - rp))));
                g2.setStroke(new BasicStroke(4));
                double rr = 48 + 26 * rp;
                g2.draw(new Ellipse2D.Double(c - rr, c - rr, 2 * rr, 2 * rr));
            }
            double u = Math.max(0, Math.min(1, (p - 0.3) / 0.3));
            if (u > 0) {
                double[] q = { 52, 78, 68, 94, 100, 58 };
                double l1 = Math.hypot(16, 16), l2 = Math.hypot(32, 36), len = u * (l1 + l2);
                Path2D.Double path = new Path2D.Double();
                path.moveTo(q[0], q[1]);
                if (len <= l1)
                    path.lineTo(q[0] + (q[2] - q[0]) * len / l1, q[1] + (q[3] - q[1]) * len / l1);
                else {
                    double s = (len - l1) / l2;
                    path.lineTo(q[2], q[3]);
                    path.lineTo(q[2] + (q[4] - q[2]) * s, q[3] + (q[5] - q[3]) * s);
                }
                g2.setColor(Color.WHITE);
                g2.setStroke(new BasicStroke(9, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(path);
            }
            g2.dispose();
        }
    }

    static class Shake extends JPanel {
        int dx;

        Shake(LayoutManager lm) {
            super(lm);
            setOpaque(false);
        }

        void shake() {
            anim(450, t -> {
                dx = (int) (Math.sin(t * Math.PI * 6) * 12 * (1 - t));
                repaint();
            }, () -> {
                dx = 0;
                repaint();
            });
        }

        @Override
        protected void paintChildren(Graphics g) {
            g.translate(dx, 0);
            super.paintChildren(g);
            g.translate(-dx, 0);
        }
    }

    // ================= App =================
    public TalaApp() {
        super("TALA - Barangay Talairon Report System");
        accounts.put("resident", new Account("resident", "resident123", "Juan Dela Cruz", "09123456789", "P-1"));
        seed();
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1060, 740);
        setMinimumSize(new Dimension(940, 660));
        setLocationRelativeTo(null);
        setContentPane(stage.layer);
        Logo lg = new Logo(64);
        lg.setSize(64, 64);
        BufferedImage im = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        lg.paint(g);
        g.dispose();
        setIconImage(im);
        go(welcomeScreen());
    }

    private void go(JPanel p) {
        stage.swap(p);
    }

    private void seed() {
        addUpdate("Advisory", "Heavy Rainfall Advisory", "Dec. 9, 2026",
                "Continued heavy rains are expected over the next few days. Residents near the canal and low-lying "
                        + "areas are advised to stay alert, prepare an emergency kit and report any flooding to the Barangay Hall.");
        addUpdate("Announcement", "Barangay Assembly This Saturday", "Dec. 8, 2026",
                "All residents are invited to the quarterly Barangay Assembly at the covered court at 8:00 AM. "
                        + "Project updates and the proposed 2027 budget will be presented.");
        addUpdate("Notice", "Scheduled Water Interruption in P-3", "Dec. 7, 2026",
                "Water service in Purok 3 will be interrupted on Dec. 12 from 9:00 AM to 3:00 PM for pipe maintenance. "
                        + "Please store enough water beforehand.");
        addUpdate("News", "New Street Lights Now Lit in P-4", "Dec. 5, 2026",
                "Following resident reports, the barangay has repaired and installed street lights along the P-4 main road. "
                        + "Thank you for helping keep Talairon safe.");
        addSeed("Garbage", "P-1 Talairon", "Oct. 9, 2026", "Pending", "Uncollected garbage along the main road.");
        addSeed("Street Light", "P-4 Talairon", "Oct. 7, 2026", "Resolved", "Street light is not working.");
        addSeed("Road", "P-5 Talairon", "Oct. 2, 2026", "In Progress", "Potholes need repair near the chapel.");
    }

    private void addUpdate(String cat, String title, String date, String body) {
        Update u = new Update();
        u.id = ++updCounter;
        u.cat = cat;
        u.title = title;
        u.date = date;
        u.body = body;
        updates.add(u);
    }

    private void addSeed(String type, String loc, String date, String status, String desc) {
        Report r = new Report();
        r.id = ++counter;
        r.type = type;
        r.location = loc;
        r.date = date;
        r.status = status;
        r.description = desc;
        r.owner = "resident";
        reports.add(r);
    }

    /** Reports that count toward totals (cancelled ones are excluded). */
    private int activeCount() {
        int n = 0;
        for (Report r : reports)
            if (!r.status.equals("Cancelled"))
                n++;
        return n;
    }

    private int countStatus(String s) {
        int n = 0;
        for (Report r : reports)
            if (r.status.equals(s))
                n++;
        return n;
    }

    // ---------- 0. Welcome screen ----------
    private JPanel welcomeScreen() {
        Scene s = new Scene(true);
        s.setLayout(new GridBagLayout());
        Card card = new Card();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(30, 80, 36, 80));

        Logo lg = new Logo(140);
        lg.setAlignmentX(0.5f);
        JLabel hi = L("Welcome to", P, 20, MUTED);
        hi.setAlignmentX(0.5f);
        JLabel name = L("TALA", B, 64, NAVY);
        name.setAlignmentX(0.5f);
        JLabel sub = L("Talairon Assistance and Local Action", B, 16, INK);
        sub.setAlignmentX(0.5f);
        JLabel brgy = L("Barangay Talairon Report System", P, 14, MUTED);
        brgy.setAlignmentX(0.5f);
        JLabel tag = L("Together for a Safer and Stronger Talairon", Font.ITALIC, 15, NAVY);
        tag.setAlignmentX(0.5f);

        Btn start = primary("Get Started", "send");
        start.setPreferredSize(new Dimension(220, 48));
        start.setMaximumSize(new Dimension(220, 48));
        start.setAlignmentX(0.5f);
        start.addActionListener(e -> go(mainMenu()));

        card.add(lg);
        card.add(Box.createVerticalStrut(6));
        card.add(hi);
        card.add(name);
        card.add(Box.createVerticalStrut(2));
        card.add(sub);
        card.add(Box.createVerticalStrut(4));
        card.add(brgy);
        card.add(Box.createVerticalStrut(18));
        card.add(tag);
        card.add(Box.createVerticalStrut(24));
        card.add(start);
        s.add(card);
        return s;
    }

    // ---------- 1. Main menu ----------
    private JPanel mainMenu() {
        guestMode = false;
        currentUser = null; // returning to the main menu always signs the resident out
        Scene s = new Scene(true);
        JPanel head = new JPanel();
        head.setOpaque(false);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.setBorder(new EmptyBorder(34, 0, 0, 0));
        JPanel brand = new JPanel(new FlowLayout(FlowLayout.CENTER, 22, 0));
        brand.setOpaque(false);
        brand.add(new Logo(120));
        JPanel words = new JPanel();
        words.setOpaque(false);
        words.setLayout(new BoxLayout(words, BoxLayout.Y_AXIS));
        words.add(L("TALA", B, 62, NAVY));
        words.add(L("Talairon Assistance and Local Action", B, 15, INK));
        brand.add(words);
        brand.setAlignmentX(0.5f);
        JLabel tag = L("Together for a Safer and Stronger Talairon", Font.ITALIC, 16, NAVY);
        tag.setAlignmentX(0.5f);
        head.add(brand);
        head.add(Box.createVerticalStrut(8));
        head.add(tag);
        s.add(head, BorderLayout.NORTH);

        Tile a = new Tile("megaphone", "Report a Concern", "Log in to submit & track");
        Tile b = new Tile("people", "Guest Report", "No login needed");
        Tile c = new Tile("shield", "Barangay Official", "Manage & summarize reports");
        a.addActionListener(e -> {
            guestMode = false;
            go(residentAuth(false)); // residents must log in first
        });
        b.addActionListener(e -> {
            guestMode = true;
            go(concernForm());
        });
        c.addActionListener(e -> go(loginScreen()));
        JPanel row = flow(FlowLayout.CENTER, 26, a, b, c);
        row.setBorder(new EmptyBorder(26, 0, 0, 0));
        s.add(row, BorderLayout.CENTER);
        JButton track = link("Sent a guest report? Track it with your reference number");
        track.addActionListener(e -> go(trackScreen("")));
        JPanel foot = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        foot.setOpaque(false);
        foot.setBorder(new EmptyBorder(0, 0, 50, 0));
        foot.add(track);
        s.add(foot, BorderLayout.SOUTH);
        return s;
    }

    // ---------- 2. Resident menu ----------
    private JPanel residentMenu() {
        JPanel p = new JPanel(new BorderLayout());
        String[][] top = { { "Dashboard", "home" }, { "Submit a Concern", "doc" }, { "My Reports", "list" } };
        p.add(sidebar("Dashboard", "Resident Portal", top, new String[0][],
                currentUser == null ? "Resident" : currentUser.name, it -> {
                    switch (it) {
                        case "Submit a Concern":
                            guestMode = false;
                            go(concernForm());
                            break;
                        case "My Reports":
                            go(myReports());
                            break;
                        default:
                            go(residentMenu());
                    }
                }, () -> go(logoutScreen(false))), BorderLayout.WEST);
        p.add(updatesPage(false), BorderLayout.CENTER);
        return p;
    }

    // ---------- Community updates (resident view + official management) ----------
    private JPanel updateCard(Update u, boolean official) {
        Color c = catColor(u.cat);
        UCard card = new UCard(c);
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(new Pill(u.cat, catIcon(u.cat), c), BorderLayout.WEST);
        head.add(L(u.date + "  \u2022  " + u.author, P, 12, MUTED), BorderLayout.EAST);
        head.setAlignmentX(0f);
        head.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        JLabel title = L(u.title, B, 17, INK);
        title.setAlignmentX(0f);
        JLabel body = new JLabel("<html><body style='width:560px'>" + html(u.body) + "</body></html>");
        body.setFont(f(P, 14));
        body.setForeground(new Color(0x3A4660));
        body.setAlignmentX(0f);
        card.add(head);
        card.add(Box.createVerticalStrut(8));
        card.add(title);
        card.add(Box.createVerticalStrut(4));
        card.add(body);
        if (official) {
            Btn edit = new Btn("Edit", "edit", new Color(0xD9DEE8), INK);
            Btn del = new Btn("Delete", "trash", RED, Color.WHITE);
            for (Btn b : new Btn[] { edit, del }) {
                b.setPreferredSize(new Dimension(104, 36));
                b.setFont(f(B, 13));
            }
            edit.addActionListener(e -> go(updateForm(u)));
            del.addActionListener(e -> {
                int ok = JOptionPane.showConfirmDialog(this, "Delete \"" + u.title + "\"?", "Delete Update",
                        JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                if (ok == JOptionPane.YES_OPTION) {
                    updates.remove(u);
                    go(manageUpdates());
                    stage.toast("Update deleted", false);
                }
            });
            JPanel acts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            acts.setOpaque(false);
            acts.add(edit);
            acts.add(del);
            acts.setAlignmentX(0f);
            acts.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
            card.add(Box.createVerticalStrut(8));
            card.add(acts);
        }
        return card;
    }

    private JPanel updatesPage(boolean official) {
        JPanel body = plain();
        body.add(new Banner("megaphone", "Community Updates"), BorderLayout.NORTH);
        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setOpaque(false);
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setBackground(BG);
        wrap.setBorder(new EmptyBorder(6, 24, 16, 24));
        wrap.add(list, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(wrap);
        sp.setBorder(null);
        sp.getViewport().setBackground(BG);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        String[] cur = { "All" };
        Runnable fill = () -> {
            list.removeAll();
            int n = 0;
            for (Update u : updates)
                if (cur[0].equals("All") || u.cat.equals(cur[0])) {
                    list.add(updateCard(u, official));
                    list.add(Box.createVerticalStrut(6));
                    n++;
                }
            if (n == 0) {
                JLabel e = L(cur[0].equals("All") ? "No community updates yet." : "No " + cur[0] + " posts yet.", P, 15,
                        MUTED);
                e.setBorder(new EmptyBorder(40, 0, 0, 0));
                list.add(e);
            }
            list.revalidate();
            list.repaint();
            SwingUtilities.invokeLater(() -> sp.getVerticalScrollBar().setValue(0));
        };

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        bar.setOpaque(false);
        ButtonGroup grp = new ButtonGroup();
        String[] names = { "All", "News", "Notice", "Advisory", "Announcement" };
        int[] widths = { 74, 96, 96, 110, 136 };
        for (int i = 0; i < names.length; i++) {
            String nm = names[i];
            Chip ch = new Chip(nm, nm.equals("All") ? "list" : catIcon(nm));
            ch.setPreferredSize(new Dimension(widths[i], 38));
            ch.setSelected(i == 0);
            ch.addActionListener(e -> {
                cur[0] = nm;
                fill.run();
            });
            grp.add(ch);
            bar.add(ch);
        }
        bar.setAlignmentX(0f);
        String first = currentUser == null ? "" : currentUser.name.split("\\s+")[0];
        JLabel greet = L(official ? "Post news, notices, advisories and announcements for residents."
                : (first.isEmpty() ? "" : "Hello, " + first + "!  ") + "Here is the latest from Barangay Talairon.", P,
                14, MUTED);
        greet.setAlignmentX(0f);
        JPanel head = new JPanel();
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.setBackground(BG);
        head.setBorder(new EmptyBorder(14, 30, 6, 24));
        head.add(greet);
        head.add(Box.createVerticalStrut(8));
        head.add(bar);

        JPanel mid = plain();
        mid.add(head, BorderLayout.NORTH);
        mid.add(sp);
        body.add(mid, BorderLayout.CENTER);
        fill.run();
        if (official) {
            Btn add = primary("New Update", "plus");
            add.addActionListener(e -> go(updateForm(null)));
            JPanel south = flow(FlowLayout.RIGHT, 24, add);
            south.setBackground(BG);
            south.setOpaque(true);
            body.add(south, BorderLayout.SOUTH);
        }
        return body;
    }

    private JPanel manageUpdates() {
        return shell("Community Updates", updatesPage(true));
    }

    private JPanel updateForm(Update ex) {
        JPanel body = plain();
        body.add(new Banner("megaphone", ex == null ? "New Community Update" : "Edit Community Update"),
                BorderLayout.NORTH);
        Scene bg = new Scene(false);
        bg.setLayout(new GridBagLayout());

        String[] sel = { ex == null ? null : ex.cat };
        ButtonGroup grp = new ButtonGroup();
        JPanel chips = new JPanel(new GridLayout(1, 4, 8, 0));
        chips.setOpaque(false);
        for (String cat : CATS) {
            Chip ch = new Chip(cat, catIcon(cat));
            ch.setSelected(cat.equals(sel[0]));
            ch.addActionListener(e -> sel[0] = cat);
            grp.add(ch);
            chips.add(ch);
        }
        JTextField title = new JTextField(ex == null ? "" : ex.title);
        JPanel titleF = iconField("doc", title);
        JTextArea msg = new JTextArea(ex == null ? "" : ex.body);
        JScrollPane msgF = area(msg, 7);

        Card card = new Card();
        card.setLayout(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.insets = new Insets(4, 0, 4, 0);
        c.gridy = 0;
        card.add(Box.createRigidArea(new Dimension(640, 0)), c);
        c.gridy++;
        c.insets = new Insets(6, 0, 4, 0);
        card.add(lbl("list", "Category"), c);
        c.gridy++;
        c.insets = new Insets(4, 0, 4, 0);
        card.add(chips, c);
        c.gridy++;
        c.insets = new Insets(10, 0, 4, 0);
        card.add(lbl("doc", "Title"), c);
        c.gridy++;
        c.insets = new Insets(4, 0, 4, 0);
        card.add(titleF, c);
        c.gridy++;
        c.insets = new Insets(10, 0, 4, 0);
        card.add(lbl("news", "Message"), c);
        c.gridy++;
        c.insets = new Insets(4, 0, 4, 0);
        card.add(msgF, c);

        Btn cancel = secondary("Cancel", "back"), save = primary(ex == null ? "Publish" : "Save Changes", "send");
        cancel.addActionListener(e -> go(manageUpdates()));
        save.addActionListener(e -> {
            if (sel[0] == null || title.getText().trim().isEmpty() || msg.getText().trim().isEmpty()) {
                stage.toast("Please choose a category and fill in title and message", true);
                return;
            }
            if (ex == null) {
                Update u = new Update();
                u.id = ++updCounter;
                u.cat = sel[0];
                u.title = title.getText().trim();
                u.body = msg.getText().trim();
                u.date = new SimpleDateFormat("MMM. d, yyyy", Locale.ENGLISH).format(new Date());
                updates.add(0, u);
            } else {
                ex.cat = sel[0];
                ex.title = title.getText().trim();
                ex.body = msg.getText().trim();
            }
            go(manageUpdates());
            stage.toast(ex == null ? "Update published to residents" : "Update saved", false);
        });
        JPanel btns = new JPanel(new BorderLayout());
        btns.setOpaque(false);
        btns.add(cancel, BorderLayout.WEST);
        btns.add(save, BorderLayout.EAST);
        c.gridy++;
        c.insets = new Insets(16, 0, 0, 0);
        card.add(btns, c);
        bg.add(card);
        body.add(bg, BorderLayout.CENTER);
        return shell("Community Updates", body);
    }

    // ---------- 3. Submit a concern ----------
    private JPanel concernForm() {
        if (!guestMode && currentUser == null)
            return residentAuth(false); // safety net: residents can't file without logging in
        JPanel p = new JPanel(new BorderLayout());
        p.add(new Banner("megaphone", "Submit a Barangay Concern" + (guestMode ? "  \u2022  Anonymous" : "")),
                BorderLayout.NORTH);
        Scene bgp = new Scene(false);
        bgp.setLayout(new GridBagLayout());

        String[] sel = { null };
        ButtonGroup grp = new ButtonGroup();
        JPanel chips = new JPanel(new GridLayout(1, 5, 8, 0));
        chips.setOpaque(false);
        for (String t : TYPES) {
            Chip ch = new Chip(t, iconFor(t));
            ch.addActionListener(e -> sel[0] = t);
            grp.add(ch);
            chips.add(ch);
        }
        JTextField loc = new JTextField();
        JPanel locF = iconField("pin", loc);
        JTextArea desc = new JTextArea();
        JScrollPane descF = area(desc, 4);
        JTextField name = new JTextField(), phone = new JTextField();
        JPanel nameF = iconField("user", name), phoneF = iconField("phone", phone);
        if (!guestMode && currentUser != null) {
            name.setText(currentUser.name);
            phone.setText(currentUser.phone);
        }
        if (guestMode) {
            name.setEnabled(false);
            phone.setEnabled(false);
            nameF.setBackground(new Color(0xF0F2F6));
            phoneF.setBackground(new Color(0xF0F2F6));
        }
        JPanel two = new JPanel(new GridLayout(1, 2, 14, 0));
        two.setOpaque(false);
        two.add(nameF);
        two.add(phoneF);

        Card card = new Card();
        card.setLayout(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.insets = new Insets(4, 0, 4, 0);
        c.gridy = 0;
        card.add(Box.createRigidArea(new Dimension(640, 0)), c);
        if (guestMode) {
            JLabel info = L("Guest report \u2014 no login needed. Your name and phone are not collected.", B, 13,
                    new Color(0x8A5A00));
            info.setIcon(new Ico("shield", 16, new Color(0xB27F00)));
            info.setIconTextGap(8);
            info.setOpaque(true);
            info.setBackground(new Color(0xFFF3CC));
            info.setBorder(new EmptyBorder(8, 12, 8, 12));
            c.gridy++;
            card.add(info, c);
            JLabel how = new JLabel("<html><div style='width:560px'><b>How it works:</b> &nbsp;1) Choose the type, location"
                    + " and description &nbsp;\u2192&nbsp; 2) Submit &nbsp;\u2192&nbsp; 3) Keep your <b>reference number</b>."
                    + " Use <i>Track a Report</i> on the main menu to see its status later.</div></html>");
            how.setFont(f(P, 12));
            how.setForeground(INK);
            how.setOpaque(true);
            how.setBackground(SOFT);
            how.setBorder(new EmptyBorder(8, 12, 8, 12));
            c.gridy++;
            card.add(how, c);
        }
        c.gridy++;
        c.insets = new Insets(10, 0, 4, 0);
        card.add(lbl("list", "1.  Concern Type"), c);
        c.gridy++;
        c.insets = new Insets(4, 0, 4, 0);
        card.add(chips, c);
        c.gridy++;
        c.insets = new Insets(10, 0, 4, 0);
        card.add(lbl("pin", "2.  Location  (e.g. Purok 3, near the chapel)"), c);
        c.gridy++;
        c.insets = new Insets(4, 0, 4, 0);
        card.add(locF, c);
        c.gridy++;
        c.insets = new Insets(10, 0, 4, 0);
        card.add(lbl("doc", "3.  Description  (what is the problem?)"), c);
        c.gridy++;
        c.insets = new Insets(4, 0, 4, 0);
        card.add(descF, c);
        if (!guestMode) {
            c.gridy++;
            c.insets = new Insets(10, 0, 4, 0);
            card.add(lbl("user", "Reporter Information (Optional)"), c);
            c.gridy++;
            c.insets = new Insets(4, 0, 4, 0);
            card.add(two, c);
        }

        Btn cancel = secondary("Cancel", "cross"), submit = primary(guestMode ? "Submit Report" : "Submit", "send");
        cancel.addActionListener(e -> go(guestMode ? mainMenu() : residentMenu()));
        submit.addActionListener(e -> {
            locF.setBorder(new RoundB(LINE));
            descF.setBorder(new RoundB(LINE));
            String miss = null;
            if (sel[0] == null)
                miss = "Step 1: please choose a concern type";
            else if (loc.getText().trim().isEmpty()) {
                miss = "Step 2: please enter the location";
                locF.setBorder(new RoundB(RED));
            } else if (desc.getText().trim().isEmpty()) {
                miss = "Step 3: please describe the concern";
                descF.setBorder(new RoundB(RED));
            }
            if (miss != null) {
                stage.toast(miss, true);
                return;
            }
            Report r = new Report();
            r.id = ++counter;
            r.type = sel[0];
            r.location = loc.getText().trim();
            r.description = desc.getText().trim();
            r.name = guestMode ? "" : name.getText().trim();
            r.phone = guestMode ? "" : phone.getText().trim();
            r.guest = guestMode;
            r.owner = guestMode || currentUser == null ? "" : currentUser.user;
            r.date = new SimpleDateFormat("MMM. d, yyyy", Locale.ENGLISH).format(new Date());
            reports.add(r);
            go(confirmation(r));
        });
        c.gridy++;
        c.insets = new Insets(16, 0, 0, 0);
        JPanel btns = new JPanel(new BorderLayout());
        btns.setOpaque(false);
        btns.add(cancel, BorderLayout.WEST); // back/cancel on the left side
        btns.add(submit, BorderLayout.EAST);
        card.add(btns, c);

        bgp.add(card);
        p.add(bgp, BorderLayout.CENTER);
        return p;
    }

    // ---------- 4. Confirmation ----------
    private JPanel confirmation(Report r) {
        Scene s = new Scene(true);
        JPanel mid = new JPanel(new GridBagLayout());
        mid.setOpaque(false);
        Card card = new Card();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(24, 60, 30, 60));
        CheckAnim chk = new CheckAnim();
        chk.setAlignmentX(0.5f);
        JLabel ok = L("Report Submitted Successfully!", B, 26, INK);
        ok.setAlignmentX(0.5f);
        JLabel thanks = L("Thank you for helping build a stronger Talairon.", P, 14, MUTED);
        thanks.setAlignmentX(0.5f);
        JLabel refT = L("Reference Number", B, 13, MUTED);
        refT.setAlignmentX(0.5f);
        JLabel ref = L(" ", B, 30, NAVY);
        ref.setAlignmentX(0.5f);
        JPanel box = new JPanel();
        box.setBackground(SOFT);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBorder(new EmptyBorder(12, 50, 12, 50));
        box.add(refT);
        box.add(ref);
        box.setAlignmentX(0.5f);
        boolean resident = !r.guest && currentUser != null;
        Btn back = secondary(resident ? "Back to Menu" : "Back to Main Menu", "back");
        back.setPreferredSize(new Dimension(200, 42));
        back.addActionListener(e -> go(resident ? residentMenu() : mainMenu()));
        s.add(backBar(back), BorderLayout.NORTH);
        card.add(chk);
        card.add(Box.createVerticalStrut(8));
        card.add(ok);
        card.add(Box.createVerticalStrut(6));
        card.add(thanks);
        card.add(Box.createVerticalStrut(18));
        card.add(box);
        card.add(Box.createVerticalStrut(14));
        JLabel next = new JLabel("<html><div style='text-align:center;width:430px'>"
                + (r.guest ? "<b>Please save this number.</b> As a guest you have no account, so this is the only way"
                        + " to check your report later: choose <i>Track a Report</i> on the main menu."
                        : "You can follow the status of this report anytime under <b>My Reports</b>.")
                + "</div></html>");
        next.setFont(f(P, 13));
        next.setForeground(INK);
        next.setAlignmentX(0.5f);
        card.add(next);
        card.add(Box.createVerticalStrut(14));
        Btn copy = secondary("Copy Number", "doc"), nextBtn = primary(r.guest ? "Track This Report" : "View My Reports",
                r.guest ? "search" : "list");
        copy.setPreferredSize(new Dimension(170, 42));
        nextBtn.setPreferredSize(new Dimension(200, 42));
        copy.addActionListener(e -> {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(new java.awt.datatransfer.StringSelection(r.ref()), null);
                stage.toast("Reference number copied", false);
            } catch (Exception ex) {
                stage.toast("Could not copy. Please write the number down.", true);
            }
        });
        nextBtn.addActionListener(e -> go(r.guest ? trackScreen(r.ref()) : myReports()));
        JPanel acts = flow(FlowLayout.CENTER, 12, copy, nextBtn);
        acts.setAlignmentX(0.5f);
        card.add(acts);
        mid.add(card);
        s.add(mid, BorderLayout.CENTER);
        String full = r.ref();
        Timer delay = new Timer(750,
                e -> anim(700, t -> ref.setText(full.substring(0, (int) Math.round(full.length() * t))), null));
        delay.setRepeats(false);
        delay.start();
        return s;
    }

    // ---------- 5. My reports (resident) ----------
    private JPanel myReports() {
        JPanel p = plain();
        p.add(new Banner("list", "My Reports"), BorderLayout.NORTH);
        List<Report> mine = new ArrayList<>(); // newest first
        for (int i = reports.size() - 1; i >= 0; i--) {
            Report r = reports.get(i);
            if (!r.guest && currentUser != null && r.owner.equals(currentUser.user))
                mine.add(r);
        }
        DefaultTableModel m = new DefaultTableModel(
                new String[] { "Ref. No.", "Concern Type", "Location", "Date Submitted", "Status" }, 0);
        for (Report r : mine)
            m.addRow(new Object[] { r.ref(), r.type, r.location, r.date, r.status });
        JTable t = table(m, 1, 4);
        int[] cw = { 150, 150, 230, 130, 140 };
        for (int i = 0; i < cw.length; i++)
            t.getColumnModel().getColumn(i).setPreferredWidth(cw[i]);
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(m);
        t.setRowSorter(sorter);

        String[] cur = { "All" };
        JTextField search = new JTextField();
        JPanel sf = iconField("search", search);
        sf.setPreferredSize(new Dimension(250, 38));
        Runnable apply = () -> sorter.setRowFilter(rowFilter(search.getText(), cur[0]));
        onType(search, apply);
        Chip[] chips = new Chip[FILTERS.length];
        JPanel chipBar = statusFilter(mine, cur, apply, chips, false);

        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.add(chipBar, BorderLayout.WEST);
        row.add(sf, BorderLayout.EAST);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        row.setAlignmentX(0f);
        JLabel legend = L("Pending: received   \u2022   In Progress: being handled   \u2022   Resolved: completed"
                + "   \u2022   Cancelled: withdrawn by you", P, 12, MUTED);
        legend.setAlignmentX(0f);
        legend.setBorder(new EmptyBorder(8, 6, 8, 0));
        JPanel north = new JPanel();
        north.setOpaque(false);
        north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
        north.add(row);
        north.add(legend);

        // status explanation for the selected report
        JPanel info = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
                g2.setColor(LINE);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
                g2.dispose();
            }
        };
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        info.setBorder(new EmptyBorder(10, 18, 10, 18));
        info.setPreferredSize(new Dimension(10, 108));
        JLabel stL = L(" ", B, 15, INK), hpL = L(" ", P, 13, MUTED), rmL = new JLabel(" ");
        rmL.setFont(f(P, 13));
        rmL.setForeground(INK);
        for (JLabel l : new JLabel[] { stL, hpL, rmL })
            l.setAlignmentX(0f);
        info.add(stL);
        info.add(Box.createVerticalStrut(2));
        info.add(hpL);
        info.add(Box.createVerticalStrut(4));
        info.add(rmL);
        Runnable show = () -> {
            int row0 = t.getSelectedRow();
            if (row0 < 0) {
                stL.setIcon(null);
                stL.setForeground(INK);
                stL.setText(mine.isEmpty() ? "You haven't submitted any reports yet"
                        : t.getRowCount() == 0 ? "No reports match this filter" : "Select a report to see its status");
                hpL.setText(mine.isEmpty() ? "Choose New Report below to send your first concern to the barangay."
                        : "Click a row in the table to see what its status means and any remarks from the barangay.");
                rmL.setText(" ");
                return;
            }
            Report r = mine.get(t.convertRowIndexToModel(row0));
            stL.setIcon(new Ico(statusIcon(r.status), 20, pill(r.status)[1]));
            stL.setIconTextGap(8);
            stL.setForeground(pill(r.status)[1]);
            stL.setText(r.status + "   \u2022   " + r.ref());
            hpL.setText(statusHelp(r.status) + (r.updated.isEmpty() ? "" : "   Last updated: " + r.updated));
            rmL.setText("<html><div style='width:800px'><b>Barangay remarks:</b> "
                    + (r.remarks.isEmpty() ? "<i>none yet</i>" : html(r.remarks)) + "</div></html>");
        };
        t.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting())
                show.run();
        });
        if (t.getRowCount() > 0)
            t.setRowSelectionInterval(0, 0);
        show.run();

        JPanel mid = plain();
        mid.setBorder(new EmptyBorder(14, 24, 6, 24));
        mid.add(north, BorderLayout.NORTH);
        mid.add(tableScroll(t));
        JPanel infoWrap = plain();
        infoWrap.setBorder(new EmptyBorder(10, 0, 0, 0));
        infoWrap.add(info);
        mid.add(infoWrap, BorderLayout.SOUTH);
        p.add(mid, BorderLayout.CENTER);

        Btn back = secondary("Back to Menu", "back"), view = primary("View Details", "doc"),
                add = secondary("New Report", "plus");
        view.setPreferredSize(new Dimension(170, 42));
        add.setPreferredSize(new Dimension(160, 42));
        back.addActionListener(e -> go(residentMenu()));
        add.addActionListener(e -> {
            guestMode = false;
            go(concernForm());
        });
        Runnable open = () -> {
            int row0 = t.getSelectedRow();
            if (row0 < 0) {
                stage.toast("Select a report first", true);
                return;
            }
            go(details(mine.get(t.convertRowIndexToModel(row0)), false));
        };
        view.addActionListener(e -> open.run());
        t.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2)
                    open.run();
            }
        });
        JPanel south = new JPanel(new BorderLayout());
        south.setBackground(BG);
        south.setBorder(new EmptyBorder(4, 24, 14, 24));
        south.add(back, BorderLayout.WEST);
        south.add(flow(FlowLayout.RIGHT, 10, add, view), BorderLayout.EAST);
        p.add(south, BorderLayout.SOUTH);
        return p;
    }

    // ---------- 5a. Track a guest report ----------
    private JPanel trackScreen(String prefill) {
        Scene s = new Scene(true);
        Btn back = secondary("Back to Main Menu", "back");
        back.setPreferredSize(new Dimension(200, 42));
        back.addActionListener(e -> go(mainMenu()));
        s.add(backBar(back), BorderLayout.NORTH);
        JPanel mid = new JPanel(new GridBagLayout());
        mid.setOpaque(false);
        Shake sh = new Shake(new BorderLayout());
        Card card = new Card();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(18, 40, 26, 40));
        JLabel ic = new JLabel(new Ico("search", 44, NAVY));
        ic.setAlignmentX(0.5f);
        JLabel t1 = L("Track a Report", B, 24, NAVY), t2 = L("Enter the reference number you received after your guest report",
                P, 13, MUTED);
        t1.setAlignmentX(0.5f);
        t2.setAlignmentX(0.5f);
        JTextField ref = new JTextField(prefill);
        JPanel refG = group("doc", "Reference Number  (e.g. TALA-2026-0004)", iconField("doc", ref), 380);
        Btn check = primary("Check Status", "search");
        check.setPreferredSize(new Dimension(380, 44));
        check.setMaximumSize(new Dimension(380, 44));
        check.setAlignmentX(0.5f);
        JPanel result = new JPanel();
        result.setOpaque(false);
        result.setLayout(new BoxLayout(result, BoxLayout.Y_AXIS));
        result.setAlignmentX(0.5f);
        card.add(ic);
        card.add(Box.createVerticalStrut(4));
        card.add(t1);
        card.add(Box.createVerticalStrut(2));
        card.add(t2);
        card.add(Box.createVerticalStrut(14));
        card.add(refG);
        card.add(Box.createVerticalStrut(8));
        card.add(check);
        card.add(Box.createVerticalStrut(10));
        card.add(result);

        Runnable run = () -> {
            result.removeAll();
            String q = ref.getText().trim().toUpperCase();
            if (q.matches("\\d{1,4}"))
                q = String.format("TALA-2026-%04d", Integer.parseInt(q));
            Report found = null;
            for (Report r : reports)
                if (r.guest && r.ref().equals(q))
                    found = r;
            if (found == null) {
                sh.shake();
                stage.toast(q.isEmpty() ? "Please enter your reference number" : "No guest report found with that number",
                        true);
                result.revalidate();
                result.repaint();
                mid.revalidate();
                return;
            }
            JPanel box = new JPanel();
            box.setBackground(SOFT);
            box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
            box.setBorder(new EmptyBorder(12, 16, 12, 16));
            box.setMaximumSize(new Dimension(380, 200));
            Color sc = pill(found.status)[1];
            JLabel st = L(found.status, B, 18, sc);
            st.setIcon(new Ico(statusIcon(found.status), 22, sc));
            st.setIconTextGap(8);
            JLabel what = L(found.type + "  \u2022  " + found.location, B, 13, INK);
            JLabel when = L("Submitted " + found.date + (found.updated.isEmpty() ? "" : "   \u2022   Updated " + found.updated), P,
                    12, MUTED);
            JLabel help = new JLabel("<html><div style='width:340px'>" + statusHelp(found.status) + "</div></html>");
            help.setFont(f(P, 13));
            help.setForeground(INK);
            JLabel rm = new JLabel("<html><div style='width:340px'><b>Barangay remarks:</b> "
                    + (found.remarks.isEmpty() ? "<i>none yet</i>" : html(found.remarks)) + "</div></html>");
            rm.setFont(f(P, 13));
            rm.setForeground(INK);
            for (JLabel l : new JLabel[] { st, what, when, help, rm })
                l.setAlignmentX(0f);
            box.add(st);
            box.add(Box.createVerticalStrut(4));
            box.add(what);
            box.add(when);
            box.add(Box.createVerticalStrut(8));
            box.add(help);
            box.add(Box.createVerticalStrut(6));
            box.add(rm);
            box.setAlignmentX(0.5f);
            result.add(box);
            result.revalidate();
            result.repaint();
            mid.revalidate();
        };
        check.addActionListener(e -> run.run());
        ref.addActionListener(e -> run.run());
        if (!prefill.isEmpty())
            run.run();
        sh.add(card);
        mid.add(sh);
        s.add(mid, BorderLayout.CENTER);
        return s;
    }

    // ---------- 5b. Resident login / sign-up ----------
    private JPanel pair(JComponent a, JComponent b, int w) {
        JPanel r = new JPanel(new GridLayout(1, 2, 12, 0));
        r.setOpaque(false);
        r.add(a);
        r.add(b);
        r.setMaximumSize(new Dimension(w, 76));
        r.setAlignmentX(0.5f);
        return r;
    }

    private JPanel residentAuth(boolean register) {
        Scene s = new Scene(true);
        Btn back = secondary("Back to Main Menu", "back");
        back.setPreferredSize(new Dimension(200, 42));
        back.addActionListener(e -> go(mainMenu()));
        s.add(backBar(back), BorderLayout.NORTH);

        JPanel mid = new JPanel(new GridBagLayout());
        mid.setOpaque(false);
        Shake sh = new Shake(new BorderLayout());
        Card card = new Card();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(register ? 8 : 18, 40, register ? 14 : 24, 40));
        int W = register ? 440 : 320, half = (W - 12) / 2;

        Logo lg = new Logo(register ? 56 : 72);
        lg.setAlignmentX(0.5f);
        JLabel t1 = L(register ? "Create Resident Account" : "Resident Login", B, register ? 22 : 24, NAVY);
        t1.setAlignmentX(0.5f);
        JLabel t2 = L(register ? "Step 1 of 2  \u2022  Your details, then verify your mobile number"
                : "Log in to submit and track your reports", P, 13, MUTED);
        t2.setAlignmentX(0.5f);
        card.add(lg);
        card.add(t1);
        card.add(Box.createVerticalStrut(2));
        card.add(t2);
        card.add(Box.createVerticalStrut(register ? 6 : 12));

        JTextField fullName = new JTextField(), phone = new JTextField(), user = new JTextField();
        JPasswordField pass = new JPasswordField(), pass2 = new JPasswordField();
        JComboBox<String> purok = new JComboBox<>(PUROKS);
        purok.setFont(f(P, 14));
        JCheckBox agree = new JCheckBox("I live in Barangay Talairon and the details above are correct.");
        agree.setOpaque(false);
        agree.setFont(f(P, 12));
        agree.setAlignmentX(0.5f);
        JLabel rules = new JLabel(" ");
        rules.setFont(f(P, 12));
        rules.setAlignmentX(0.5f);
        Btn go = primary(register ? "Continue  \u2022  Verify Mobile Number" : "Login", register ? "phone" : "shield");
        go.setPreferredSize(new Dimension(W, 44));
        go.setMaximumSize(new Dimension(W, 44));
        go.setAlignmentX(0.5f);

        if (register) {
            card.add(pair(group("user", "Full Name", iconField("user", fullName), half),
                    group("phone", "Mobile No. (09XXXXXXXXX)", iconField("phone", phone), half), W));
            card.add(pair(group("pin", "Purok", purok, half), group("user", "Username", iconField("user", user), half),
                    W));
            card.add(pair(group("lock", "Password", passField(pass, false), half),
                    group("lock", "Confirm Password", passField(pass2, false), half), W));
            Runnable upd = () -> {
                String pw = new String(pass.getPassword()), pw2 = new String(pass2.getPassword());
                boolean len = pw.length() >= 6, mix = pw.matches(".*[A-Za-z].*") && pw.matches(".*\\d.*"),
                        same = !pw.isEmpty() && pw.equals(pw2);
                rules.setText("<html>" + chk(len, "6+ characters") + " &nbsp; " + chk(mix, "letters &amp; numbers")
                        + " &nbsp; " + chk(same, "passwords match") + "</html>");
            };
            onType(pass, upd);
            onType(pass2, upd);
            upd.run();
            card.add(rules);
            card.add(Box.createVerticalStrut(4));
            card.add(agree);
        } else {
            card.add(group("user", "Username", iconField("user", user), W));
            card.add(Box.createVerticalStrut(4));
            card.add(group("lock", "Password", passField(pass, true), W));
        }
        card.add(Box.createVerticalStrut(8));
        card.add(go);
        card.add(Box.createVerticalStrut(4));
        JButton sw = link(register ? "Already have an account? Log in" : "No account yet? Sign up");
        sw.setAlignmentX(0.5f);
        sw.addActionListener(e -> go(residentAuth(!register)));
        card.add(sw);

        Runnable submit = () -> {
            String u = user.getText().trim(), pw = new String(pass.getPassword());
            if (!register) {
                Account ac = accounts.get(u.toLowerCase());
                if (ac != null && ac.pass.equals(pw)) {
                    currentUser = ac;
                    guestMode = false;
                    go(residentMenu());
                    stage.toast("Welcome, " + ac.name.split("\\s+")[0] + "!", false);
                } else {
                    sh.shake();
                    pass.setText("");
                    stage.toast("Invalid username or password", true);
                }
                return;
            }
            String nm = fullName.getText().trim(), ph = phone.getText().trim().replaceAll("[\\s-]", ""),
                    pw2 = new String(pass2.getPassword());
            boolean phoneUsed = false;
            for (Account a : accounts.values())
                if (a.phone.equals(ph))
                    phoneUsed = true;
            String err = null;
            if (nm.isEmpty() || ph.isEmpty() || u.isEmpty() || pw.isEmpty())
                err = "Please fill in all the fields";
            else if (nm.length() < 3 || !nm.matches("[\\p{L} .'-]+"))
                err = "Enter your full name (letters only)";
            else if (!ph.matches("09\\d{9}"))
                err = "Mobile number must be 11 digits, e.g. 09123456789";
            else if (purok.getSelectedIndex() == 0)
                err = "Please select your purok";
            else if (!u.matches("[A-Za-z0-9_]{4,}"))
                err = "Username: 4+ letters, numbers or underscores";
            else if (pw.length() < 6 || !pw.matches(".*[A-Za-z].*") || !pw.matches(".*\\d.*"))
                err = "Password needs 6+ characters with letters and numbers";
            else if (!pw.equals(pw2))
                err = "Passwords do not match";
            else if (accounts.containsKey(u.toLowerCase()) || u.equalsIgnoreCase("admin"))
                err = "That username is already taken";
            else if (phoneUsed)
                err = "That mobile number is already registered";
            else if (!agree.isSelected())
                err = "Please confirm that you live in Barangay Talairon";
            if (err != null) {
                sh.shake();
                stage.toast(err, true);
                return;
            }
            go(verifyScreen(new Account(u, pw, nm, ph, (String) purok.getSelectedItem())));
        };
        go.addActionListener(e -> submit.run());
        (register ? pass2 : pass).addActionListener(e -> submit.run());

        sh.add(card);
        mid.add(sh);
        s.add(mid, BorderLayout.CENTER);
        return s;
    }

    /** Step 2 of registration: confirm the mobile number with a 6-digit code (simulated, no SMS is sent). */
    private JPanel verifyScreen(Account ac) {
        String[] code = { newCode() };
        int[] tries = { 3 };
        Scene s = new Scene(true);
        Btn back = secondary("Back", "back");
        back.setPreferredSize(new Dimension(140, 42));
        back.addActionListener(e -> go(residentAuth(true)));
        s.add(backBar(back), BorderLayout.NORTH);
        JPanel mid = new JPanel(new GridBagLayout());
        mid.setOpaque(false);
        Shake sh = new Shake(new BorderLayout());
        Card card = new Card();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(20, 50, 26, 50));

        JLabel ic = new JLabel(new Ico("phone", 46, NAVY));
        ic.setAlignmentX(0.5f);
        JLabel t1 = L("Verify Your Mobile Number", B, 24, NAVY);
        t1.setAlignmentX(0.5f);
        String masked = ac.phone.substring(0, 2) + "\u2022\u2022\u2022\u2022\u2022" + ac.phone.substring(7);
        JLabel t2 = new JLabel("<html><div style='text-align:center'>Step 2 of 2  \u2022  Enter the 6-digit code we sent to <b>"
                + masked + "</b></div></html>");
        t2.setFont(f(P, 13));
        t2.setForeground(MUTED);
        t2.setAlignmentX(0.5f);
        JLabel demo = L("Demo mode: no real SMS is sent. Your code is " + code[0], B, 13, new Color(0x8A5A00));
        demo.setIcon(new Ico("shield", 16, new Color(0xB27F00)));
        demo.setIconTextGap(8);
        demo.setOpaque(true);
        demo.setBackground(new Color(0xFFF3CC));
        demo.setBorder(new EmptyBorder(8, 12, 8, 12));
        demo.setAlignmentX(0.5f);

        JTextField codeF = new JTextField();
        codeF.setFont(f(B, 28));
        codeF.setHorizontalAlignment(SwingConstants.CENTER);
        codeF.setBorder(new EmptyBorder(2, 4, 2, 4));
        ((AbstractDocument) codeF.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override
            public void insertString(FilterBypass fb, int off, String str, AttributeSet a) throws BadLocationException {
                replace(fb, off, 0, str, a);
            }

            @Override
            public void replace(FilterBypass fb, int off, int len, String str, AttributeSet a)
                    throws BadLocationException {
                String add = str == null ? "" : str.replaceAll("\\D", "");
                if (fb.getDocument().getLength() - len + add.length() <= 6)
                    super.replace(fb, off, len, add, a);
            }
        });
        JPanel codeBox = new JPanel(new BorderLayout());
        codeBox.setBackground(Color.WHITE);
        codeBox.setBorder(new RoundB(LINE));
        codeBox.add(codeF);
        focusRing(codeBox, codeF);
        codeBox.setPreferredSize(new Dimension(240, 60));
        codeBox.setMaximumSize(new Dimension(240, 60));
        codeBox.setAlignmentX(0.5f);

        Btn verify = primary("Verify & Create Account", "check");
        verify.setPreferredSize(new Dimension(320, 44));
        verify.setMaximumSize(new Dimension(320, 44));
        verify.setAlignmentX(0.5f);
        JButton resend = link("Didn't get a code? Send a new one");
        resend.setAlignmentX(0.5f);
        resend.addActionListener(e -> {
            code[0] = newCode();
            tries[0] = 3;
            codeF.setText("");
            demo.setText("Demo mode: no real SMS is sent. Your code is " + code[0]);
            stage.toast("A new code was sent", false);
        });
        Runnable doVerify = () -> {
            if (codeF.getText().equals(code[0])) {
                accounts.put(ac.user.toLowerCase(), ac);
                currentUser = ac;
                guestMode = false;
                go(residentMenu());
                stage.toast("Mobile number verified. Welcome, " + ac.name.split("\\s+")[0] + "!", false);
                return;
            }
            tries[0]--;
            sh.shake();
            codeF.setText("");
            if (tries[0] <= 0) {
                go(residentAuth(true));
                stage.toast("Too many wrong codes. Please register again.", true);
            } else
                stage.toast("Wrong code. " + tries[0] + " attempt" + (tries[0] == 1 ? "" : "s") + " left", true);
        };
        verify.addActionListener(e -> doVerify.run());
        codeF.addActionListener(e -> doVerify.run());

        card.add(ic);
        card.add(Box.createVerticalStrut(4));
        card.add(t1);
        card.add(Box.createVerticalStrut(4));
        card.add(t2);
        card.add(Box.createVerticalStrut(14));
        card.add(demo);
        card.add(Box.createVerticalStrut(16));
        card.add(codeBox);
        card.add(Box.createVerticalStrut(16));
        card.add(verify);
        card.add(Box.createVerticalStrut(6));
        card.add(resend);
        sh.add(card);
        mid.add(sh);
        s.add(mid, BorderLayout.CENTER);
        SwingUtilities.invokeLater(codeF::requestFocusInWindow);
        return s;
    }

    // ---------- 6. Official login ----------
    private JPanel loginScreen() {
        Scene s = new Scene(true);
        JPanel mid = new JPanel(new GridBagLayout());
        mid.setOpaque(false);
        Shake sh = new Shake(new BorderLayout());
        Card card = new Card();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(22, 40, 28, 40));
        Logo lg = new Logo(76);
        lg.setAlignmentX(0.5f);
        JLabel t1 = L("Barangay Official Login", B, 24, NAVY);
        t1.setAlignmentX(0.5f);
        JLabel t2 = L("Authorized personnel only", P, 13, MUTED);
        t2.setAlignmentX(0.5f);
        JTextField user = new JTextField();
        JPasswordField pass = new JPasswordField();
        JPanel uf = iconField("user", user), pf = passField(pass, true);
        for (JPanel q : new JPanel[] { uf, pf }) {
            q.setMaximumSize(new Dimension(320, 46));
            q.setPreferredSize(new Dimension(320, 46));
            q.setAlignmentX(0.5f);
        }
        Btn login = primary("Login", "shield"), back = secondary("Back to Main Menu", "back");
        login.setPreferredSize(new Dimension(320, 44));
        login.setMaximumSize(new Dimension(320, 44));
        login.setAlignmentX(0.5f);
        back.setPreferredSize(new Dimension(200, 42));
        s.add(backBar(back), BorderLayout.NORTH);
        Runnable doLogin = () -> {
            if (user.getText().trim().equals("admin") && new String(pass.getPassword()).equals("admin123")) {
                go(dashboard());
                stage.toast("Welcome back, Barangay Official!", false);
            } else {
                sh.shake();
                pass.setText("");
                stage.toast("Invalid username or password", true);
            }
        };
        login.addActionListener(e -> doLogin.run());
        pass.addActionListener(e -> doLogin.run());
        back.addActionListener(e -> go(mainMenu()));
        card.add(lg);
        card.add(t1);
        card.add(Box.createVerticalStrut(2));
        card.add(t2);
        card.add(Box.createVerticalStrut(18));
        card.add(uf);
        card.add(Box.createVerticalStrut(10));
        card.add(pf);
        card.add(Box.createVerticalStrut(16));
        card.add(login);
        sh.add(card);
        mid.add(sh);
        s.add(mid, BorderLayout.CENTER);
        return s;
    }

    // ---------- Sidebar + official shell ----------
    private JPanel sidebar(String active) {
        return sidebar(active, "Official Portal",
                new String[][] { { "Dashboard", "home" }, { "Manage Reports", "doc" },
                        { "Community Updates", "megaphone" }, { "Report Summary", "chart" } },
                new String[0][], "Brgy. Official", it -> {
                    switch (it) {
                        case "Manage Reports":
                            go(manageReports());
                            break;
                        case "Community Updates":
                            go(manageUpdates());
                            break;
                        case "Report Summary":
                            go(summary());
                            break;
                        default:
                            go(dashboard());
                    }
                }, () -> go(logoutScreen(true)));
    }

    private JPanel sidebar(String active, String portal, String[][] top, String[][] bottom, String whoText,
            java.util.function.Consumer<String> nav, Runnable logout) {
        JPanel s = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setPaint(new GradientPaint(0, 0, NAVY, 0, getHeight(), DEEP));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        s.setLayout(new BoxLayout(s, BoxLayout.Y_AXIS));
        s.setBorder(new EmptyBorder(18, 14, 14, 14));
        s.setPreferredSize(new Dimension(236, 10));
        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        brand.setOpaque(false);
        brand.add(new Logo(44));
        JPanel w = new JPanel();
        w.setOpaque(false);
        w.setLayout(new BoxLayout(w, BoxLayout.Y_AXIS));
        w.add(L("TALA", B, 22, Color.WHITE));
        w.add(L(portal, P, 12, new Color(0xB8CCF2)));
        brand.add(w);
        brand.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
        brand.setAlignmentX(0f);
        s.add(brand);
        s.add(Box.createVerticalStrut(24));
        for (String[] it : top)
            addNav(s, it, active, nav);
        s.add(Box.createVerticalGlue());
        for (String[] it : bottom)
            addNav(s, it, active, nav);
        s.add(Box.createVerticalStrut(6));
        Btn out = new Btn("Log Out", "exit", new Color(0xE5483A), Color.WHITE);
        out.setFont(f(B, 15));
        out.setPreferredSize(new Dimension(180, 46));
        out.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
        out.setAlignmentX(0f);
        out.addActionListener(e -> logout.run());
        s.add(out);
        s.add(Box.createVerticalStrut(14));
        JLabel who = L(whoText, B, 13, Color.WHITE);
        who.setIcon(new Ico("user", 18, GOLD));
        who.setIconTextGap(8);
        who.setAlignmentX(0f);
        s.add(who);
        return s;
    }

    private void addNav(JPanel s, String[] it, String active, java.util.function.Consumer<String> nav) {
        Nav n = new Nav(it[0], it[1], it[0].equals(active));
        n.setAlignmentX(0f);
        n.addActionListener(e -> nav.accept(it[0]));
        s.add(n);
        s.add(Box.createVerticalStrut(6));
    }

    private JPanel shell(String active, JComponent body) {
        JPanel p = new JPanel(new BorderLayout());
        p.add(sidebar(active), BorderLayout.WEST);
        p.add(body, BorderLayout.CENTER);
        return p;
    }

    // ---------- 7. Dashboard ----------
    private JPanel dashboard() {
        Scene body = new Scene(true);
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setBorder(new EmptyBorder(28, 28, 0, 28));
        JLabel h1 = L("Welcome, Barangay Official!", B, 28, NAVY);
        JLabel h2 = L("Manage community reports efficiently  \u2022  " +
                new SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.ENGLISH).format(new Date()), P, 14, MUTED);
        h1.setAlignmentX(0f);
        h2.setAlignmentX(0f);
        top.add(h1);
        top.add(Box.createVerticalStrut(4));
        top.add(h2);
        top.add(Box.createVerticalStrut(18));
        JPanel stats = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        stats.setOpaque(false);
        stats.add(new StatCard("doc", "Total Reports", activeCount(), NAVY));
        stats.add(new StatCard("clock", "Pending", countStatus("Pending"), GOLD));
        stats.add(new StatCard("sync", "In Progress", countStatus("In Progress"), BLUE));
        stats.add(new StatCard("checkc", "Resolved", countStatus("Resolved"), GREEN));
        stats.setAlignmentX(0f);
        top.add(stats);
        body.add(top, BorderLayout.NORTH);

        Tile m = new Tile("doc", "Manage Reports", "Review & update status");
        Tile sm = new Tile("chart", "Report Summary", "Totals & charts");
        Tile cu = new Tile("megaphone", "Community Updates", "Post news & advisories");
        cu.addActionListener(e -> go(manageUpdates()));
        m.addActionListener(e -> go(manageReports()));
        sm.addActionListener(e -> go(summary()));
        JPanel row = flow(FlowLayout.LEFT, 14, m, cu, sm);
        row.setBorder(new EmptyBorder(14, 22, 0, 0));
        body.add(row, BorderLayout.CENTER);
        return shell("Dashboard", body);
    }

    // ---------- Manage reports (list) ----------
    private static final String[] QUICK_REMARKS = { "Quick remark (optional)...",
            "Report received. Our team will inspect the area soon.",
            "Scheduled for action within 3 working days. Thank you for your patience.",
            "Our team is currently working on this concern.",
            "Resolved. Thank you for reporting this concern!",
            "We need more details. Please add a note describing the exact location." };

    private JPanel manageReports() {
        JPanel body = plain();
        body.add(new Banner("doc", "Manage Reports"), BorderLayout.NORTH);
        List<Report> list = new ArrayList<>(); // newest first
        for (int i = reports.size() - 1; i >= 0; i--)
            list.add(reports.get(i));
        DefaultTableModel m = new DefaultTableModel(
                new String[] { "Ref. No.", "Concern Type", "Location", "Date", "Status" }, 0);
        for (Report r : list)
            m.addRow(new Object[] { r.ref(), r.type, r.location, r.date, r.status });
        JTable t = table(m, 1, 4);
        int[] cw = { 150, 150, 230, 120, 140 };
        for (int i = 0; i < cw.length; i++)
            t.getColumnModel().getColumn(i).setPreferredWidth(cw[i]);
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(m);
        t.setRowSorter(sorter);

        String[] cur = { "All" };
        JTextField search = new JTextField();
        JPanel sf = iconField("search", search);
        sf.setPreferredSize(new Dimension(210, 38));
        Runnable apply = () -> sorter.setRowFilter(rowFilter(search.getText(), cur[0]));
        onType(search, apply);
        Chip[] chips = new Chip[FILTERS.length];
        JPanel chipBar = statusFilter(list, cur, apply, chips, true);
        JPanel bar = new JPanel(new BorderLayout());
        bar.setOpaque(false);
        bar.add(chipBar, BorderLayout.WEST);
        bar.add(sf, BorderLayout.EAST);
        bar.setBorder(new EmptyBorder(0, 0, 10, 0));

        // ----- quick update panel -----
        JPanel q = new JPanel(new GridBagLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
                g2.setColor(LINE);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
                g2.dispose();
            }
        };
        q.setOpaque(false);
        q.setBorder(new EmptyBorder(10, 16, 10, 16));
        JLabel qt = L("Select a report above to update its status and add remarks", B, 14, MUTED);
        Chip[] sc = new Chip[3];
        ButtonGroup sg = new ButtonGroup();
        Color[] onCol = { new Color(0xB27F00), BLUE, GREEN };
        String[] auto = { "Report received. Our team will review it soon.", "Our team is now working on this concern.",
                "This concern has been resolved. Thank you for reporting!" };
        JTextArea rem = new JTextArea();
        JScrollPane remF = area(rem, 3);
        JPanel sChips = new JPanel(new GridLayout(1, 3, 6, 0));
        sChips.setOpaque(false);
        for (int i = 0; i < 3; i++) {
            int idx = i;
            sc[i] = new Chip(STATUSES[i], statusIcon(STATUSES[i])).color(onCol[i]);
            sc[i].setPreferredSize(new Dimension(112, 38));
            sc[i].addActionListener(e -> {
                String tx = rem.getText().trim();
                if (tx.isEmpty() || Arrays.asList(auto).contains(tx))
                    rem.setText(auto[idx]);
            });
            sg.add(sc[i]);
            sChips.add(sc[i]);
        }
        JComboBox<String> quick = new JComboBox<>(QUICK_REMARKS);
        quick.setFont(f(P, 13));
        quick.addActionListener(e -> {
            int i = quick.getSelectedIndex();
            if (i > 0) {
                rem.setText((String) quick.getSelectedItem());
                quick.setSelectedIndex(0);
            }
        });
        Btn save = primary("Save Update", "save");
        save.setPreferredSize(new Dimension(160, 40));
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.NORTHWEST;
        c.insets = new Insets(2, 0, 2, 12);
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        q.add(qt, c);
        c.gridwidth = 1;
        c.gridy = 1;
        q.add(lbl("sync", "Status"), c);
        c.gridx = 1;
        c.insets = new Insets(2, 0, 2, 0);
        q.add(lbl("save", "Remarks  (visible to resident)"), c);
        c.gridx = 0;
        c.gridy = 2;
        c.insets = new Insets(2, 0, 2, 12);
        q.add(sChips, c);
        c.gridy = 3;
        q.add(quick, c);
        c.gridx = 1;
        c.gridy = 2;
        c.gridheight = 2;
        c.weightx = 1;
        c.weighty = 1;
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(2, 0, 2, 0);
        q.add(remF, c);
        c.gridy = 4;
        c.gridheight = 1;
        c.weighty = 0;
        c.fill = GridBagConstraints.NONE;
        c.anchor = GridBagConstraints.EAST;
        c.insets = new Insets(4, 0, 0, 0);
        q.add(save, c);

        Report[] sel = { null };
        Runnable load = () -> {
            Report r = sel[0];
            boolean can = r != null && !r.status.equals("Cancelled");
            qt.setText(r == null ? "Select a report above to update its status and add remarks"
                    : r.ref() + "  \u2022  " + r.type + "  \u2022  " + r.location
                            + (can ? "" : "   (cancelled by the resident \u2013 it can't be updated)"));
            qt.setForeground(r == null ? MUTED : NAVY);
            int si = r == null ? -1 : Arrays.asList(STATUSES).indexOf(r.status);
            for (int i = 0; i < 3; i++) {
                sc[i].setEnabled(can);
                if (i == si)
                    sc[i].setSelected(true);
            }
            if (si < 0)
                sg.clearSelection();
            rem.setEnabled(can);
            rem.setText(r == null ? "" : r.remarks);
            quick.setEnabled(can);
            save.setEnabled(can);
        };
        t.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting())
                return;
            int row = t.getSelectedRow();
            sel[0] = row < 0 ? null : list.get(t.convertRowIndexToModel(row));
            load.run();
        });
        save.addActionListener(e -> {
            Report r = sel[0];
            if (r == null) {
                stage.toast("Select a report first", true);
                return;
            }
            int si = -1;
            for (int i = 0; i < 3; i++)
                if (sc[i].isSelected())
                    si = i;
            String rm = rem.getText().trim();
            if (si < 0) {
                stage.toast("Choose a status first", true);
                return;
            }
            String ns = STATUSES[si];
            if (ns.equals(r.status) && rm.equals(r.remarks)) {
                stage.toast("No changes to save", true);
                return;
            }
            if (ns.equals("Resolved") && rm.isEmpty()) {
                stage.toast("Please add a remark before marking it Resolved", true);
                rem.requestFocusInWindow();
                return;
            }
            r.status = ns;
            r.remarks = rm;
            r.updated = today();
            int mr = list.indexOf(r);
            m.setValueAt(ns, mr, 4);
            refreshCounts(list, chips);
            stage.toast(r.ref() + " updated to " + ns, false);
        });

        JPanel qWrap = plain();
        qWrap.setBorder(new EmptyBorder(10, 0, 0, 0));
        qWrap.add(q);
        JPanel mid = plain();
        mid.setBorder(new EmptyBorder(14, 24, 6, 24));
        mid.add(bar, BorderLayout.NORTH);
        mid.add(tableScroll(t));
        mid.add(qWrap, BorderLayout.SOUTH);
        body.add(mid, BorderLayout.CENTER);

        Btn open = primary("Open Full Details", "doc");
        open.setPreferredSize(new Dimension(190, 42));
        Runnable openIt = () -> {
            int row = t.getSelectedRow();
            if (row < 0) {
                stage.toast("Select a report first", true);
                return;
            }
            go(details(list.get(t.convertRowIndexToModel(row)), true));
        };
        open.addActionListener(e -> openIt.run());
        t.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2)
                    openIt.run();
            }
        });
        JPanel south = flow(FlowLayout.RIGHT, 24, open);
        south.setBackground(BG);
        south.setOpaque(true);
        body.add(south, BorderLayout.SOUTH);
        return shell("Manage Reports", body);
    }

    // ---------- 8. Report details (official editable / resident read-only)
    // ----------
    private JPanel details(Report r, boolean official) {
        JPanel body = plain();
        body.add(new Banner("doc", "Report Details  \u2022  " + r.ref()), BorderLayout.NORTH);
        Scene bg = new Scene(false);
        bg.setLayout(new GridBagLayout());

        boolean cancelled = r.status.equals("Cancelled");
        boolean pending = r.status.equals("Pending");
        // Resident permissions: edit core fields only while Pending; add a note while Pending / In Progress;
        // delete only while Pending or after cancelling.
        boolean canEditCore = !official && pending;
        boolean canNote = !official && !r.guest && (pending || r.status.equals("In Progress"));
        boolean canDelete = !official && (pending || cancelled);
        Color readOnlyBg = new Color(0xF6F8FC);

        Stepper stepper = new Stepper(Math.max(0, Arrays.asList(STATUSES).indexOf(r.status)));
        JLabel cancelledNotice = L(
                official ? "This report was cancelled by the resident." : "You cancelled this report.", B, 15, RED);
        cancelledNotice.setIcon(new Ico("cross", 18, RED));
        cancelledNotice.setIconTextGap(8);
        cancelledNotice.setHorizontalAlignment(SwingConstants.CENTER);
        cancelledNotice.setPreferredSize(new Dimension(10, 60));
        JComboBox<String> status = new JComboBox<>(cancelled ? new String[] { "Cancelled" } : STATUSES);
        status.setSelectedItem(r.status);
        status.setFont(f(P, 14));
        status.setEnabled(official && !cancelled);
        status.addActionListener(e -> {
            if (!cancelled)
                stepper.set(status.getSelectedIndex());
        });
        JTextArea remarks = new JTextArea(r.remarks);
        remarks.setEditable(official);
        remarks.setBackground(official ? Color.WHITE : readOnlyBg);
        JScrollPane remF = area(remarks, 2);
        JTextArea desc = new JTextArea(r.description);
        desc.setEditable(canEditCore);
        desc.setBackground(canEditCore ? Color.WHITE : readOnlyBg);
        JScrollPane descF = area(desc, 2);
        JTextArea note = new JTextArea(r.residentNote);
        note.setEditable(canNote);
        note.setBackground(canNote ? Color.WHITE : readOnlyBg);
        JScrollPane noteF = area(note, 2);
        JComboBox<String> typeBox = new JComboBox<>(TYPES);
        typeBox.setSelectedItem(r.type);
        typeBox.setFont(f(P, 14));
        JTextField locTf = new JTextField(r.location);
        JPanel locF = iconField("pin", locTf);

        Card card = new Card();
        card.setLayout(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(3, 6, 3, 6);
        c.anchor = GridBagConstraints.NORTHWEST;
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.weightx = 1;
        card.add(cancelled ? cancelledNotice : stepper, c);
        c.gridwidth = 1;
        String reporter = r.guest ? "Anonymous (Guest)"
                : r.name.isEmpty() ? "Not provided" : r.name + (r.phone.isEmpty() ? "" : "  |  " + r.phone);
        List<Object[]> rows = new ArrayList<>();
        rows.add(new Object[] { "list", "Type", canEditCore ? typeBox : L(r.type, P, 14, INK) });
        rows.add(new Object[] { "pin", "Location", canEditCore ? locF : L(r.location, P, 14, INK) });
        rows.add(new Object[] { "clock", "Date Submitted", L(r.date, P, 14, INK) });
        if (official)
            rows.add(new Object[] { "user", "Reporter", L(reporter, P, 14, INK) });
        rows.add(new Object[] { "doc", "Description", descF });
        if (!r.guest)
            rows.add(new Object[] { "news", "Resident Note", noteF });
        rows.add(new Object[] { "sync", "Status", status });
        rows.add(new Object[] { "save", "Remarks / Update", remF });
        int y = 1;
        for (Object[] row : rows) {
            c.gridy = y++;
            c.gridx = 0;
            c.weightx = 0;
            card.add(lbl((String) row[0], (String) row[1]), c);
            c.gridx = 1;
            c.weightx = 1;
            card.add((JComponent) row[2], c);
        }
        c.gridx = 0;
        c.gridwidth = 2;
        c.gridy = y;
        c.insets = new Insets(14, 6, 0, 6);
        card.add(Box.createRigidArea(new Dimension(560, 0)), c);

        Btn cancel = secondary(official ? "Cancel" : "Back", official ? "cross" : "back"),
                save = primary(official ? "Save" : "Save Changes", "save");
        cancel.addActionListener(e -> go(official ? manageReports() : myReports()));
        if (!official) {
            cancel.setPreferredSize(new Dimension(120, 42));
            save.setPreferredSize(new Dimension(160, 42));
        }
        save.addActionListener(e -> {
            if (official) {
                if (!cancelled)
                    r.status = (String) status.getSelectedItem();
                r.remarks = remarks.getText().trim();
                r.updated = today();
                go(manageReports());
                stage.toast("Report " + r.ref() + " updated", false);
                return;
            }
            if (canEditCore) {
                String loc = locTf.getText().trim(), ds = desc.getText().trim();
                if (loc.isEmpty() || ds.isEmpty()) {
                    stage.toast("Location and description can't be empty", true);
                    return;
                }
                r.type = (String) typeBox.getSelectedItem();
                r.location = loc;
                r.description = ds;
            }
            if (canNote)
                r.residentNote = note.getText().trim();
            go(myReports());
            stage.toast("Report " + r.ref() + " updated", false);
        });

        Btn cancelReport = new Btn("Cancel Report", "cross", GOLD, INK);
        cancelReport.setPreferredSize(new Dimension(160, 42));
        cancelReport.addActionListener(e -> {
            int ok = JOptionPane.showConfirmDialog(this,
                    "Cancel report " + r.ref() + "?\nThe barangay will see it as cancelled.", "Cancel Report",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok == JOptionPane.YES_OPTION) {
                r.status = "Cancelled";
                go(myReports());
                stage.toast("Report " + r.ref() + " cancelled", false);
            }
        });
        Btn delete = new Btn("Delete", "trash", RED, Color.WHITE);
        delete.setPreferredSize(new Dimension(120, 42));
        delete.addActionListener(e -> {
            int ok = JOptionPane.showConfirmDialog(this,
                    "Permanently delete report " + r.ref() + "?\nThis cannot be undone.", "Delete Report",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok == JOptionPane.YES_OPTION) {
                reports.remove(r);
                go(myReports());
                stage.toast("Report deleted", false);
            }
        });
        JPanel actions = flow(FlowLayout.RIGHT, 10);
        if (canDelete)
            actions.add(delete);
        if (!official && pending)
            actions.add(cancelReport);
        if (official || canEditCore || canNote)
            actions.add(save);
        c.gridy = y + 1;
        JPanel btns = new JPanel(new BorderLayout());
        btns.setOpaque(false);
        btns.add(cancel, BorderLayout.WEST);
        btns.add(actions, BorderLayout.EAST);
        card.add(btns, c);
        bg.add(card);
        body.add(bg, BorderLayout.CENTER);
        return official ? shell("Manage Reports", body) : body;
    }

    // ---------- 9. Report summary ----------
    private String summaryText() {
        StringBuilder sb = new StringBuilder("TALA - Barangay Talairon Report Summary\nGenerated: ")
                .append(new SimpleDateFormat("MMM. d, yyyy h:mm a", Locale.ENGLISH).format(new Date()))
                .append("\n\nTotal Reports: ").append(activeCount()).append("  (cancelled excluded: ")
                .append(countStatus("Cancelled")).append(")\n\nBy Status\n");
        for (String s : STATUSES)
            sb.append(String.format("  %-14s %d%n", s, countStatus(s)));
        sb.append("\nBy Concern Type\n");
        for (String t : TYPES) {
            int n = 0;
            for (Report r : reports)
                if (r.type.equals(t) && !r.status.equals("Cancelled"))
                    n++;
            sb.append(String.format("  %-14s %d%n", t, n));
        }
        return sb.toString();
    }

    private JPanel summary() {
        JPanel body = plain();
        body.add(new Banner("chart", "Report Summary"), BorderLayout.NORTH);
        int[] st = new int[3], tv = new int[TYPES.length];
        for (int i = 0; i < 3; i++)
            st[i] = countStatus(STATUSES[i]);
        for (Report r : reports)
            if (!r.status.equals("Cancelled"))
                for (int i = 0; i < TYPES.length; i++)
                    if (r.type.equals(TYPES[i]))
                        tv[i]++;
        JPanel mid = plain();
        mid.setBorder(new EmptyBorder(22, 24, 8, 24));
        mid.add(new SummaryView(activeCount(), st, tv));
        body.add(mid, BorderLayout.CENTER);
        Btn gen = primary("Generate Report", "print"), back = secondary("Back", "back");
        gen.setPreferredSize(new Dimension(200, 42));
        gen.addActionListener(e -> generateReport());
        back.addActionListener(e -> go(dashboard()));
        JPanel south = new JPanel(new BorderLayout());
        south.setBackground(BG);
        south.setBorder(new EmptyBorder(8, 24, 16, 24));
        south.add(back, BorderLayout.WEST);
        south.add(gen, BorderLayout.EAST);
        body.add(south, BorderLayout.SOUTH);
        return shell("Report Summary", body);
    }

    private void generateReport() {
        String text = summaryText();
        JTextArea area = new JTextArea(text, 16, 36);
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        Object[] opts = { "Save as .txt", "Close" };
        int choice = JOptionPane.showOptionDialog(this, new JScrollPane(area), "Generated Report",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, opts, opts[1]);
        if (choice == 0) {
            JFileChooser fc = new JFileChooser();
            fc.setSelectedFile(new File("TALA_Report_Summary.txt"));
            if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                try (PrintWriter w = new PrintWriter(fc.getSelectedFile(), "UTF-8")) {
                    w.print(text);
                    stage.toast("Saved " + fc.getSelectedFile().getName(), false);
                } catch (IOException ex) {
                    stage.toast("Could not save file", true);
                }
            }
        }
    }

    // ---------- 10. Logout ----------
    private JPanel logoutScreen(boolean official) {
        Scene s = new Scene(true);
        s.setLayout(new GridBagLayout());
        Card card = new Card();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(28, 60, 30, 60));
        JLabel ic = new JLabel(new Ico("exit", 56, NAVY));
        ic.setAlignmentX(0.5f);
        JLabel q1 = L("Are you sure you want to", B, 24, INK),
                q2 = L(official ? "exit the system?" : "log out of your account?", B, 24, INK);
        q1.setAlignmentX(0.5f);
        q2.setAlignmentX(0.5f);
        Btn yes = primary("Yes", "check"), no = secondary("No", "cross");
        yes.addActionListener(e -> go(mainMenu()));
        no.addActionListener(e -> go(official ? dashboard() : residentMenu()));
        JPanel row = flow(FlowLayout.CENTER, 20, yes, no);
        row.setAlignmentX(0.5f);
        card.add(ic);
        card.add(Box.createVerticalStrut(14));
        card.add(q1);
        card.add(q2);
        card.add(Box.createVerticalStrut(20));
        card.add(row);
        s.add(card);
        return s;
    }

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        SwingUtilities.invokeLater(() -> new TalaApp().setVisible(true));
    }
}
