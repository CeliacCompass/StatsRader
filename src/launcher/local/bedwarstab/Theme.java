package local.bedwarstab;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.plaf.basic.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

/**
 * "Liquid glass" desktop theme built around the neon radar logo. The window paints one colourful backdrop;
 * every glass surface shows the part of that backdrop behind it, frosted (blurred), tinted and lit with a
 * bright rim, like Apple's Liquid Glass. All controls keep native Swing keyboard and accessibility behaviour.
 */
final class Theme {
    static final Color BG = new Color(0x03181F), CARD = new Color(0x0A242A), INPUT = new Color(0x051B21);
    static final Color LINE = new Color(0x1A3F42), TEXT = new Color(0xF2FFFA), MUTED = new Color(0x9FC4BA);
    static final Color ACCENT = new Color(0x2CF5A0), ACCENT_DEEP = new Color(0x12B877), WARN = new Color(0xF5C451);
    /** Solid colours for popups, which float above the window and cannot show the backdrop. */
    private static final Color POPUP = new Color(0x0C2A31), POPUP_SELECTED = new Color(0x15483F);
    static final Font BODY = new Font("Segoe UI", Font.PLAIN, 13);

    /** Neon mark with glow, shown inside the app. */
    static BufferedImage logo() { return image("/statsrader-logo.png", "StatsRader-Logo"); }
    /** Flat mark on a transparent background, used for the window and taskbar. */
    static BufferedImage icon() { return image("/statsrader-icon.png", "StatsRader-Icon"); }
    /** The icon at the sizes Windows asks for, so the taskbar never upscales a tiny image. */
    static java.util.List<Image> icons() {
        BufferedImage icon = icon(); java.util.List<Image> sizes = new java.util.ArrayList<>();
        for (int size : new int[]{16, 20, 24, 32, 40, 48, 64, 128, 256}) sizes.add(icon.getScaledInstance(size, size, Image.SCALE_SMOOTH));
        return sizes;
    }
    private static BufferedImage image(String resource, String name) {
        try { return ImageIO.read(Theme.class.getResourceAsStream(resource)); }
        catch (Exception e) { throw new IllegalStateException(name + " fehlt im Programmpaket", e); }
    }
    static void install() {
        try { UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName()); } catch (Exception ignored) { }
        for (String key : new String[]{"Label", "Button", "TextField", "PasswordField", "ComboBox", "CheckBox", "TextArea", "OptionPane"}) {
            UIManager.put(key + ".font", BODY); UIManager.put(key + ".foreground", TEXT); UIManager.put(key + ".background", CARD);
        }
        UIManager.put("Panel.background", BG); UIManager.put("OptionPane.background", BG);
        UIManager.put("ToolTip.background", POPUP); UIManager.put("ToolTip.foreground", TEXT);
        UIManager.put("ToolTip.border", new CompoundBorder(new LineBorder(LINE, 1, true), new EmptyBorder(5, 8, 5, 8)));
        UIManager.put("ComboBox.selectionBackground", POPUP_SELECTED); UIManager.put("ComboBox.selectionForeground", TEXT);
        UIManager.put("Button.disabledText", MUTED);
        UIManager.put("ScrollBar.width", 10);
    }

    static JPanel plain(LayoutManager layout) { JPanel p = new JPanel(layout); p.setOpaque(false); return p; }
    static JLabel label(String text, int size, Color color, boolean bold) {
        JLabel label = new JLabel(text); label.setFont(BODY.deriveFont(bold ? Font.BOLD : Font.PLAIN, (float)size)); label.setForeground(color); return label;
    }
    static JPanel column() { JPanel p = plain(null); p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS)); return p; }
    static void add(JPanel column, JComponent child) { child.setAlignmentX(Component.LEFT_ALIGNMENT); column.add(child); }
    static void gap(JPanel p, int height) { p.add(Box.createVerticalStrut(height)); }
    static JPanel card() {
        JPanel p = new Surface(CARD); p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS)); p.setBorder(new EmptyBorder(20, 22, 20, 22)); return p;
    }
    static JPanel field(String title, JComponent input) {
        JPanel p = plain(new BorderLayout(0, 8)); JLabel name = label(title, 12, MUTED, true); name.setLabelFor(input);
        input.getAccessibleContext().setAccessibleName(title);
        p.add(name, BorderLayout.NORTH); p.add(input); p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 71)); return p;
    }

    // ---------------------------------------------------------------- glass rendering

    private static Graphics2D smooth(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g;
    }
    private static Color white(int alpha) { return new Color(255, 255, 255, alpha); }

    /**
     * Frosted glass: the blurred backdrop behind {@code c}, a soft white tint that is stronger at the top,
     * a specular sheen across the upper part and a rim that is bright on top and faint at the bottom.
     */
    static void paintGlass(Graphics2D g, JComponent c, RoundRectangle2D shape, int tintTop, int tintBottom, int sheen) {
        int w = c.getWidth(), h = c.getHeight();
        // The window backdrop if there is one, otherwise the page (preview rendering without a window).
        JComponent scene = (JComponent) SwingUtilities.getAncestorOfClass(Backdrop.class, c);
        if (scene == null) scene = (JComponent) SwingUtilities.getAncestorOfClass(Canvas.class, c);
        BufferedImage frost = scene instanceof Backdrop b ? b.frosted() : scene instanceof Canvas p ? p.frosted() : null;
        if (frost != null) {
            Point at = SwingUtilities.convertPoint(c, 0, 0, scene);
            g.setPaint(new TexturePaint(frost, new Rectangle2D.Double(-at.x, -at.y, frost.getWidth(), frost.getHeight())));
            g.fill(shape);
        }
        g.setPaint(new GradientPaint(0, 0, white(tintTop), 0, h, white(tintBottom)));
        g.fill(shape);
        if (sheen > 0) {
            Area upper = new Area(shape); upper.intersect(new Area(new Rectangle2D.Double(0, 0, w, Math.min(h, Math.max(18, h * 0.45)))));
            g.setPaint(new GradientPaint(0, 0, white(sheen), 0, (float) Math.min(h, Math.max(18, h * 0.45)), white(0)));
            g.fill(upper);
        }
        rim(g, shape, h, 125, 24);
    }
    private static void rim(Graphics2D g, RoundRectangle2D shape, int h, int top, int bottom) {
        g.setStroke(new BasicStroke(1.1f));
        g.setPaint(new GradientPaint(0, 0, white(top), 0, h, white(bottom)));
        g.draw(new RoundRectangle2D.Double(shape.getX() + 0.55, shape.getY() + 0.55, shape.getWidth() - 1.1, shape.getHeight() - 1.1,
            shape.getArcWidth(), shape.getArcHeight()));
    }
    /** A recessed glass well for text input: darker than the glass around it, lit from below, green ring on focus. */
    static void paintWell(Graphics graphics, JComponent c, boolean focus) {
        Graphics2D g = smooth(graphics);
        int w = c.getWidth(), h = c.getHeight();
        RoundRectangle2D shape = new RoundRectangle2D.Double(0, 0, w, h, 18, 18);
        g.setColor(new Color(0, 0, 0, 78)); g.fill(shape);
        g.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 55), 0, 9, new Color(0, 0, 0, 0))); g.fill(shape);
        if (focus) {
            g.setStroke(new BasicStroke(1.6f)); g.setColor(new Color(44, 245, 160, 210));
            g.draw(new RoundRectangle2D.Double(0.8, 0.8, w - 1.6, h - 1.6, 17, 17));
            g.setStroke(new BasicStroke(3f)); g.setColor(new Color(44, 245, 160, 45));
            g.draw(new RoundRectangle2D.Double(2.5, 2.5, w - 5, h - 5, 14, 14));
        } else {
            g.setStroke(new BasicStroke(1f)); g.setPaint(new GradientPaint(0, 0, white(18), 0, h, white(58)));
            g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 18, 18));
        }
        g.dispose();
    }

    /** The scrollable page. Inside a {@link Backdrop} window it is transparent; on its own (preview) it paints the scene. */
    static final class Canvas extends JPanel implements Scrollable {
        private BufferedImage backdrop, frost;
        Canvas() { super(new BorderLayout(22,20)); setOpaque(true); }
        public void addNotify() { super.addNotify(); setOpaque(SwingUtilities.getAncestorOfClass(Backdrop.class, this) == null); }
        public Dimension getPreferredScrollableViewportSize() { return new Dimension(1000,760); }
        public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) { return 24; }
        public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) { return 150; }
        public boolean getScrollableTracksViewportWidth() { return getParent().getWidth() >= 900; }
        public boolean getScrollableTracksViewportHeight() { return getParent().getHeight() >= getPreferredSize().height; }
        /** At least 1000x760, taller when the content needs it, so nothing is cut off; the page scrolls instead. */
        public Dimension getPreferredSize() { return new Dimension(1000, Math.max(760, super.getPreferredSize().height)); }
        protected void paintComponent(Graphics g) { if (isOpaque()) { ensureBackdrop(); g.drawImage(backdrop, 0, 0, null); } }
        BufferedImage frosted() { ensureBackdrop(); return frost; }
        /** Rendered once per size; glass surfaces reuse the frosted copy, so painting stays cheap. */
        private void ensureBackdrop() {
            int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
            if (backdrop != null && backdrop.getWidth() == w && backdrop.getHeight() == h) return;
            backdrop = paintBackdrop(w, h, 255);
            frost = frost(backdrop);
        }
    }
    /** The scene: deep teal with soft coloured light. {@code baseAlpha} below 255 lets the blurred desktop show through. */
    static BufferedImage paintBackdrop(int w, int h, int baseAlpha) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = smooth(image.getGraphics());
        g.setPaint(new GradientPaint(0, 0, new Color(0x05, 0x22, 0x2B, baseAlpha), 0, h, new Color(0x02, 0x0B, 0x11, baseAlpha))); g.fillRect(0, 0, w, h);
        double size = Math.max(w, h);
        light(g, w * 0.13, h * 0.20, size * 0.42, new Color(44, 245, 160, 105));   // brand green behind the logo
        light(g, w * 0.80, h * 0.06, size * 0.36, new Color(32, 196, 226, 80));    // cyan, top right
        light(g, w * 0.95, h * 0.88, size * 0.42, new Color(112, 92, 255, 62));    // violet, bottom right
        light(g, w * 0.42, h * 1.05, size * 0.38, new Color(18, 184, 119, 70));    // deep green, bottom
        light(g, w * 0.52, h * 0.42, size * 0.22, new Color(44, 245, 160, 28));    // faint glow in the middle
        g.dispose();
        return image;
    }
    private static void light(Graphics2D g, double x, double y, double radius, Color color) {
        Color clear = new Color(color.getRed(), color.getGreen(), color.getBlue(), 0);
        g.setPaint(new RadialGradientPaint(new Point2D.Double(x, y), (float) radius, new float[]{0f, 1f}, new Color[]{color, clear}));
        g.fill(new Ellipse2D.Double(x - radius, y - radius, radius * 2, radius * 2));
    }
    /** Strong, smooth blur: shrink by repeated halving, then scale back up bicubically; slightly brighter, like glass. */
    private static BufferedImage frost(BufferedImage source) {
        BufferedImage small = source;
        int target = Math.max(8, source.getWidth() / 24);
        while (small.getWidth() / 2 >= target) small = resize(small, Math.max(1, small.getWidth() / 2), Math.max(1, small.getHeight() / 2));
        BufferedImage frost = resize(small, source.getWidth(), source.getHeight());
        Graphics2D g = frost.createGraphics(); g.setColor(white(10)); g.fillRect(0, 0, frost.getWidth(), frost.getHeight()); g.dispose();
        return frost;
    }
    private static BufferedImage resize(BufferedImage image, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(image, 0, 0, w, h, null); g.dispose();
        return out;
    }

    /**
     * Root of an undecorated window: paints the scene behind all glass, rounds the window corners and lets the
     * window be resized at its edges. With {@link #setTranslucent} the scene turns partly transparent, so the
     * desktop that Windows blurs behind the window shows through.
     */
    static final class Backdrop extends JPanel {
        private static final int EDGE = 6, ARC = 24;
        private final JFrame frame;
        private BufferedImage scene, frost;
        private int sceneAlpha = 255;
        Backdrop(JFrame frame) {
            super(new BorderLayout()); this.frame = frame; setOpaque(false); setBorder(new EmptyBorder(EDGE, EDGE, EDGE, EDGE));
            Resizer resizer = new Resizer(); addMouseListener(resizer); addMouseMotionListener(resizer);
            frame.addComponentListener(new ComponentAdapter() { public void componentResized(ComponentEvent e) { reshape(); } });
            frame.addWindowStateListener(e -> reshape());
        }
        /** Only once Windows actually blurs the desktop; a sharp desktop behind text would hurt readability. */
        void setTranslucent(boolean on) { sceneAlpha = on ? 150 : 255; scene = null; repaint(); }
        boolean maximized() { return (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH; }
        /** The window shape also clips Windows' blur, so the corners stay round. */
        private void reshape() {
            try { frame.setShape(maximized() ? null : new RoundRectangle2D.Double(0, 0, frame.getWidth(), frame.getHeight(), ARC, ARC)); }
            catch (UnsupportedOperationException | IllegalComponentStateException ignored) { }
            repaint();
        }
        BufferedImage frosted() { ensure(); return frost; }
        private void ensure() {
            int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
            if (scene != null && scene.getWidth() == w && scene.getHeight() == h) return;
            scene = paintBackdrop(w, h, sceneAlpha);
            frost = frost(scene);
        }
        protected void paintComponent(Graphics graphics) {
            ensure();
            Graphics2D g = smooth(graphics);
            int w = getWidth(), h = getHeight();
            Shape window = maximized() ? new Rectangle(0, 0, w, h) : new RoundRectangle2D.Double(0, 0, w, h, ARC, ARC);
            g.setPaint(new TexturePaint(scene, new Rectangle(0, 0, scene.getWidth(), scene.getHeight()))); g.fill(window);
            if (window instanceof RoundRectangle2D round) rim(g, round, h, 80, 20);
            g.dispose();
        }
        private final class Resizer extends MouseAdapter {
            private int edge; private Point start; private Rectangle startBounds;
            private int edgeAt(Point p) {
                if (maximized()) return 0;
                int e = 0, w = getWidth(), h = getHeight();
                if (p.x < EDGE) e |= 1; if (p.x >= w - EDGE) e |= 2; if (p.y < EDGE) e |= 4; if (p.y >= h - EDGE) e |= 8;
                return e;
            }
            public void mouseMoved(MouseEvent e) { setCursor(Cursor.getPredefinedCursor(cursor(edgeAt(e.getPoint())))); }
            public void mouseExited(MouseEvent e) { if (start == null) setCursor(Cursor.getDefaultCursor()); }
            public void mousePressed(MouseEvent e) { edge = edgeAt(e.getPoint()); start = e.getLocationOnScreen(); startBounds = frame.getBounds(); }
            public void mouseReleased(MouseEvent e) { edge = 0; start = null; }
            public void mouseDragged(MouseEvent e) {
                if (edge == 0 || start == null) return;
                Point now = e.getLocationOnScreen(); int dx = now.x - start.x, dy = now.y - start.y;
                Rectangle b = new Rectangle(startBounds); Dimension min = frame.getMinimumSize();
                if ((edge & 2) != 0) b.width = Math.max(min.width, startBounds.width + dx);
                if ((edge & 8) != 0) b.height = Math.max(min.height, startBounds.height + dy);
                if ((edge & 1) != 0) { b.width = Math.max(min.width, startBounds.width - dx); b.x = startBounds.x + startBounds.width - b.width; }
                if ((edge & 4) != 0) { b.height = Math.max(min.height, startBounds.height - dy); b.y = startBounds.y + startBounds.height - b.height; }
                frame.setBounds(b);
            }
            private int cursor(int e) {
                return switch (e) {
                    case 1 -> Cursor.W_RESIZE_CURSOR; case 2 -> Cursor.E_RESIZE_CURSOR; case 4 -> Cursor.N_RESIZE_CURSOR; case 8 -> Cursor.S_RESIZE_CURSOR;
                    case 5 -> Cursor.NW_RESIZE_CURSOR; case 6 -> Cursor.NE_RESIZE_CURSOR; case 9 -> Cursor.SW_RESIZE_CURSOR; case 10 -> Cursor.SE_RESIZE_CURSOR;
                    default -> Cursor.DEFAULT_CURSOR;
                };
            }
        }
    }

    /** Apple-style title row: close, minimise and zoom lights on the left; drag to move, double-click to zoom. */
    static final class TitleBar extends JPanel {
        private final JFrame frame;
        private boolean hover;
        TitleBar(JFrame frame) {
            super(new FlowLayout(FlowLayout.LEFT, 8, 0)); this.frame = frame;
            setOpaque(false); setBorder(new EmptyBorder(9, 10, 0, 10)); setPreferredSize(new Dimension(10, 30));
            add(light(new Color(0xFF5F57), new Color(0xE0443E), "Schließen", 'x',
                () -> frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING))));
            add(light(new Color(0xFEBC2E), new Color(0xDEA123), "Minimieren", '-',
                () -> frame.setExtendedState(frame.getExtendedState() | Frame.ICONIFIED)));
            add(light(new Color(0x28C840), new Color(0x1AAB29), "Maximieren", '+', this::zoom));
            MouseAdapter drag = new MouseAdapter() {
                private Point grab;
                public void mousePressed(MouseEvent e) { grab = SwingUtilities.convertPoint(TitleBar.this, e.getPoint(), frame); }
                public void mouseReleased(MouseEvent e) { grab = null; }
                public void mouseDragged(MouseEvent e) {
                    if (grab == null || (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0) return;
                    Point screen = e.getLocationOnScreen(); frame.setLocation(screen.x - grab.x, screen.y - grab.y);
                }
                public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) zoom(); }
            };
            addMouseListener(drag); addMouseMotionListener(drag);
            frame.addWindowFocusListener(new WindowAdapter() {
                public void windowGainedFocus(WindowEvent e) { repaint(); }
                public void windowLostFocus(WindowEvent e) { repaint(); }
            });
        }
        /** Draggable title area that the page can extend into. */
        void zoom() {
            if ((frame.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0) { frame.setExtendedState(Frame.NORMAL); return; }
            GraphicsConfiguration screen = frame.getGraphicsConfiguration();
            Rectangle bounds = screen.getBounds(); Insets taskbar = Toolkit.getDefaultToolkit().getScreenInsets(screen);
            frame.setMaximizedBounds(new Rectangle(taskbar.left, taskbar.top,
                bounds.width - taskbar.left - taskbar.right, bounds.height - taskbar.top - taskbar.bottom));
            frame.setExtendedState(Frame.MAXIMIZED_BOTH);
        }
        private JButton light(Color fill, Color edge, String name, char glyph, Runnable action) {
            JButton button = new JButton() {
                protected void paintComponent(Graphics graphics) {
                    Graphics2D g = smooth(graphics);
                    double d = 12, x = (getWidth() - d) / 2, y = (getHeight() - d) / 2;
                    boolean active = frame.isActive() || hover;
                    g.setColor(active ? fill : new Color(255, 255, 255, 46)); g.fill(new Ellipse2D.Double(x, y, d, d));
                    g.setStroke(new BasicStroke(0.8f)); g.setColor(active ? edge : new Color(255, 255, 255, 40)); g.draw(new Ellipse2D.Double(x + 0.4, y + 0.4, d - 0.8, d - 0.8));
                    if (hover) {
                        g.setColor(new Color(0, 0, 0, 150)); g.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        double cx = x + d / 2, cy = y + d / 2, r = 2.6;
                        if (glyph == 'x') { g.draw(new Line2D.Double(cx - r, cy - r, cx + r, cy + r)); g.draw(new Line2D.Double(cx - r, cy + r, cx + r, cy - r)); }
                        if (glyph == '-' || glyph == '+') g.draw(new Line2D.Double(cx - r - 0.5, cy, cx + r + 0.5, cy));
                        if (glyph == '+') g.draw(new Line2D.Double(cx, cy - r - 0.5, cx, cy + r + 0.5));
                    }
                    if (hasFocus()) { g.setStroke(new BasicStroke(1.5f)); g.setColor(ACCENT); g.draw(new Ellipse2D.Double(x - 2.5, y - 2.5, d + 5, d + 5)); }
                    g.dispose();
                }
            };
            button.setPreferredSize(new Dimension(16, 16)); button.setContentAreaFilled(false); button.setBorderPainted(false);
            button.setFocusPainted(false); button.setOpaque(false); button.setToolTipText(name);
            button.getAccessibleContext().setAccessibleName(name);
            button.addActionListener(e -> action.run());
            button.addMouseListener(new MouseAdapter() {
                public void mouseEntered(MouseEvent e) { hover = true; TitleBar.this.repaint(); }
                public void mouseExited(MouseEvent e) { hover = false; TitleBar.this.repaint(); }
            });
            return button;
        }
    }

    /** Large frosted glass panel. */
    static final class Surface extends JPanel {
        Surface(Color ignored) { setOpaque(false); }
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = smooth(graphics);
            paintGlass(g, this, new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 30, 30), 26, 10, 34);
            g.dispose(); super.paintComponent(graphics);
        }
    }
    /** Small glass capsule for status badges. */
    static final class Pill extends JLabel {
        Pill(String text) {
            super(text); setFont(BODY.deriveFont(Font.BOLD, 11f)); setForeground(ACCENT);
            setBorder(new EmptyBorder(8, 16, 8, 16)); setOpaque(false);
        }
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = smooth(graphics);
            paintGlass(g, this, new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), getHeight(), getHeight()), 30, 12, 40);
            g.dispose(); super.paintComponent(graphics);
        }
    }
    /** Capsule button: glass for normal actions, glowing green glass for the main action. */
    static final class ActionButton extends JButton {
        private final boolean primary;
        ActionButton(String text, boolean primary) {
            super(text); this.primary = primary; setFont(BODY.deriveFont(Font.BOLD));
            setForeground(primary ? new Color(0x022016) : TEXT); setBorder(new EmptyBorder(11, 20, 11, 20));
            setContentAreaFilled(false); setFocusPainted(false); setOpaque(false); setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = smooth(graphics);
            int w = getWidth(), h = getHeight();
            RoundRectangle2D shape = new RoundRectangle2D.Double(0, 0, w, h, h, h);
            ButtonModel model = getModel();
            boolean hover = model.isRollover() && isEnabled(), pressed = model.isPressed();
            if (primary && isEnabled()) {
                Color top = pressed ? new Color(0x22D98D) : hover ? new Color(0x6BFFC3) : ACCENT;
                g.setPaint(new GradientPaint(0, 0, top, 0, h, pressed ? new Color(0x0E9C64) : ACCENT_DEEP)); g.fill(shape);
                Area upper = new Area(shape); upper.intersect(new Area(new Rectangle2D.Double(0, 0, w, h * 0.55)));
                g.setPaint(new GradientPaint(0, 0, white(pressed ? 40 : 105), 0, (float) (h * 0.55), white(0))); g.fill(upper);
                rim(g, shape, h, 170, 60);
            } else {
                int tint = !isEnabled() ? 8 : pressed ? 14 : hover ? 58 : 24;
                paintGlass(g, this, shape, tint, Math.max(4, tint / 3), !isEnabled() ? 12 : hover ? 70 : 42);
                if (hover) { g.setStroke(new BasicStroke(1.2f)); g.setColor(new Color(44, 245, 160, 90)); g.draw(new RoundRectangle2D.Double(0.6, 0.6, w - 1.2, h - 1.2, h, h)); }
            }
            if (hasFocus()) {
                g.setStroke(new BasicStroke(2f)); g.setColor(primary ? new Color(255, 255, 255, 220) : new Color(44, 245, 160, 220));
                g.draw(new RoundRectangle2D.Double(2, 2, w - 4, h - 4, h - 4, h - 4));
            }
            g.dispose(); super.paintComponent(graphics);
        }
    }

    // ---------------------------------------------------------------- inputs

    static void input(JTextField field) {
        field.setUI(field instanceof JPasswordField ? new BasicPasswordFieldUI() {
            protected void paintSafely(Graphics g) { paintWell(g, getComponent(), getComponent().hasFocus()); super.paintSafely(g); }
        } : new BasicTextFieldUI() {
            protected void paintSafely(Graphics g) { paintWell(g, getComponent(), getComponent().hasFocus()); super.paintSafely(g); }
        });
        field.setOpaque(false); field.setForeground(TEXT); field.setCaretColor(ACCENT);
        field.setSelectionColor(new Color(44, 245, 160, 90)); field.setSelectedTextColor(TEXT);
        field.setFont(BODY); field.setPreferredSize(new Dimension(80, 42)); field.setBorder(new EmptyBorder(9, 15, 9, 15));
        field.addFocusListener(new FocusAdapter() {
            public void focusGained(FocusEvent e) { field.repaint(); }
            public void focusLost(FocusEvent e) { field.repaint(); }
        });
    }
    static void combo(JComboBox<?> combo) {
        combo.setUI(new BasicComboBoxUI() {
            protected JButton createArrowButton() {
                JButton arrow = new JButton() {
                    protected void paintComponent(Graphics graphics) {
                        Graphics2D g = smooth(graphics);
                        int cx = getWidth() / 2, cy = getHeight() / 2;
                        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(ACCENT);
                        g.draw(new Path2D.Double() {{ moveTo(cx - 5, cy - 2); lineTo(cx, cy + 3); lineTo(cx + 5, cy - 2); }});
                        g.dispose();
                    }
                };
                arrow.setOpaque(false); arrow.setContentAreaFilled(false); arrow.setBorderPainted(false); arrow.setFocusable(false);
                arrow.setBorder(new EmptyBorder(0, 0, 0, 0)); arrow.setPreferredSize(new Dimension(36, 36));
                arrow.getAccessibleContext().setAccessibleName("Auswahl öffnen");
                return arrow;
            }
            public void paint(Graphics g, JComponent c) { paintWell(g, c, comboBox.hasFocus() || comboBox.isPopupVisible()); super.paint(g, c); }
            public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) { }
        });
        combo.setOpaque(false); combo.setForeground(TEXT); combo.setFont(BODY); combo.setPreferredSize(new Dimension(120, 42));
        combo.setBorder(new EmptyBorder(0, 6, 0, 2));
        combo.setRenderer(new DefaultListCellRenderer() {
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value == null ? "Minecraft noch nicht gestartet" : value, index, selected, focus);
                setForeground(TEXT); setBorder(new EmptyBorder(8, 10, 8, 10));
                setOpaque(index >= 0); // the closed combo shows the glass well behind the text
                setBackground(selected ? POPUP_SELECTED : POPUP);
                return this;
            }
        });
        Object popup = combo.getAccessibleContext().getAccessibleChild(0);
        if (popup instanceof BasicComboPopup list) {
            list.setBorder(new LineBorder(LINE, 1));
            list.getList().setBackground(POPUP); list.getList().setSelectionBackground(POPUP_SELECTED); list.getList().setSelectionForeground(TEXT);
        }
        combo.addFocusListener(new FocusAdapter() {
            public void focusGained(FocusEvent e) { combo.repaint(); }
            public void focusLost(FocusEvent e) { combo.repaint(); }
        });
    }
    /** Apple-style switch instead of a check box. */
    static void toggle(JCheckBox box) {
        box.setOpaque(false); box.setForeground(TEXT); box.setFont(BODY.deriveFont(Font.BOLD)); box.setFocusPainted(true);
        box.setIcon(new SwitchIcon(false)); box.setSelectedIcon(new SwitchIcon(true)); box.setIconTextGap(12);
        box.setBorder(new EmptyBorder(2, 0, 2, 0)); box.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }
    private static final class SwitchIcon implements Icon {
        private final boolean on;
        SwitchIcon(boolean on) { this.on = on; }
        public int getIconWidth() { return 44; }
        public int getIconHeight() { return 26; }
        public void paintIcon(Component c, Graphics graphics, int x, int y) {
            Graphics2D g = smooth(graphics);
            if (c != null && !c.isEnabled()) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.45f));
            RoundRectangle2D track = new RoundRectangle2D.Double(x, y, 44, 26, 26, 26);
            if (on) { g.setPaint(new GradientPaint(0, y, ACCENT, 0, y + 26, ACCENT_DEEP)); g.fill(track); }
            else { g.setColor(white(34)); g.fill(track); }
            g.setStroke(new BasicStroke(1f)); g.setPaint(new GradientPaint(0, y, white(on ? 150 : 90), 0, y + 26, white(on ? 50 : 20)));
            g.draw(new RoundRectangle2D.Double(x + 0.5, y + 0.5, 43, 25, 25, 25));
            double knobX = on ? x + 44 - 23 : x + 3;
            g.setColor(new Color(0, 0, 0, 70)); g.fill(new Ellipse2D.Double(knobX, y + 4.5, 20, 20));
            g.setPaint(new GradientPaint(0, y + 3, Color.WHITE, 0, y + 23, new Color(0xDDEEE8))); g.fill(new Ellipse2D.Double(knobX, y + 3, 20, 20));
            g.setColor(white(200)); g.setStroke(new BasicStroke(0.8f)); g.draw(new Ellipse2D.Double(knobX + 0.4, y + 3.4, 19.2, 19.2));
            g.dispose();
        }
    }
    /** Thin translucent scroll bars without track or arrow buttons. */
    static void scroll(JScrollPane pane) {
        pane.setBorder(null); pane.setOpaque(false); pane.getViewport().setOpaque(false);
        for (JScrollBar bar : new JScrollBar[]{pane.getVerticalScrollBar(), pane.getHorizontalScrollBar()}) {
            bar.setUI(new BasicScrollBarUI() {
                protected JButton createDecreaseButton(int orientation) { return none(); }
                protected JButton createIncreaseButton(int orientation) { return none(); }
                private JButton none() { JButton b = new JButton(); b.setPreferredSize(new Dimension(0, 0)); b.setVisible(false); return b; }
                protected void paintTrack(Graphics g, JComponent c, Rectangle bounds) { }
                protected void paintThumb(Graphics graphics, JComponent c, Rectangle t) {
                    if (t.isEmpty()) return;
                    Graphics2D g = smooth(graphics);
                    g.setColor(white(isThumbRollover() ? 110 : 60));
                    double size = Math.min(t.width, t.height) - 4;
                    g.fill(new RoundRectangle2D.Double(t.x + 2, t.y + 2, t.width - 4, t.height - 4, size, size));
                    g.dispose();
                }
            });
            bar.setOpaque(false); bar.setUnitIncrement(24);
        }
    }
    static final class LogoPanel extends JPanel {
        private final BufferedImage image = logo();
        LogoPanel() { setOpaque(false); setPreferredSize(new Dimension(242, 250)); setMaximumSize(new Dimension(Integer.MAX_VALUE, 250)); }
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics); Graphics2D g = (Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            int size = Math.min(getWidth(),getHeight()); g.drawImage(image,(getWidth()-size)/2,0,size,size,null); g.dispose();
        }
    }
}
