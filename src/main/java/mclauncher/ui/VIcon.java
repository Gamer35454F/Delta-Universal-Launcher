package mclauncher.ui;

import javax.swing.Icon;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/** Iconos dibujados con vectores (en una cuadrícula de 24×24). */
final class VIcon implements Icon {
    enum Kind { HOME, GEAR, USER, PLUS, PIN, BACK, FOLDER, SEARCH, PENCIL, TRASH, REFRESH, FILE, CHEVRON_RIGHT, CHEVRON_DOWN, EXTERNAL, MORE }

    private final Kind kind;
    private final int size;
    private final Color color;

    VIcon(Kind kind, int size) { this(kind, size, null); }

    VIcon(Kind kind, int size, Color color) {
        this.kind = kind;
        this.size = size;
        this.color = color;
    }

    @Override public int getIconWidth() { return size; }
    @Override public int getIconHeight() { return size; }

    @Override
    public void paintIcon(Component c, Graphics g0, int x, int y) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        Color col = color != null ? color : c != null && c.isEnabled()
                ? (c.getForeground() != null ? c.getForeground() : UIManager.getColor("Label.foreground"))
                : UIManager.getColor("Label.disabledForeground");
        g.setColor(col);
        g.translate(x, y);
        g.scale(size / 24.0, size / 24.0);
        BasicStroke stroke = new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        switch (kind) {
            case HOME -> {
                Path2D roof = new Path2D.Double();
                roof.moveTo(12, 2.5); roof.lineTo(1.8, 11.5); roof.lineTo(22.2, 11.5); roof.closePath();
                Area a = new Area(roof);
                a.add(new Area(new Rectangle2D.Double(4.5, 10, 15, 11)));
                a.subtract(new Area(new RoundRectangle2D.Double(9.6, 14, 4.8, 8, 1.5, 1.5)));
                g.fill(a);
            }
            case MORE -> {
                for (int i = 0; i < 3; i++) g.fill(new Ellipse2D.Double(2.5 + i * 7, 9.5, 5, 5));
            }
            case GEAR -> {
                Area a = new Area(new Ellipse2D.Double(5, 5, 14, 14));
                for (int i = 0; i < 8; i++) {
                    Area tooth = new Area(new RoundRectangle2D.Double(10.3, 1.6, 3.4, 5, 1, 1));
                    tooth.transform(AffineTransform.getRotateInstance(Math.toRadians(i * 45), 12, 12));
                    a.add(tooth);
                }
                a.subtract(new Area(new Ellipse2D.Double(8.6, 8.6, 6.8, 6.8)));
                g.fill(a);
            }
            case USER -> {
                Area a = new Area(new Ellipse2D.Double(7.5, 2.5, 9, 9));
                a.add(new Area(new RoundRectangle2D.Double(3.5, 13.5, 17, 9.5, 9, 9)));
                g.fill(a);
            }
            case PLUS -> {
                g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(12, 5, 12, 19);
                g.drawLine(5, 12, 19, 12);
            }
            case PIN -> {
                Path2D p = new Path2D.Double();
                p.moveTo(7, 2.5); p.lineTo(17, 2.5); p.lineTo(17, 5); p.lineTo(15.2, 5); p.lineTo(15.2, 10);
                p.lineTo(18.5, 14.5); p.lineTo(5.5, 14.5); p.lineTo(8.8, 10); p.lineTo(8.8, 5); p.lineTo(7, 5);
                p.closePath();
                g.fill(p);
                g.setStroke(stroke);
                g.drawLine(12, 14, 12, 21);
            }
            case BACK -> {
                g.setStroke(stroke);
                g.drawLine(19, 12, 5, 12);
                g.drawLine(11, 6, 5, 12);
                g.drawLine(5, 12, 11, 18);
            }
            case FOLDER -> {
                Path2D p = new Path2D.Double();
                p.moveTo(2.5, 5); p.lineTo(9.5, 5); p.lineTo(11.5, 7.5); p.lineTo(21.5, 7.5);
                p.lineTo(21.5, 19.5); p.lineTo(2.5, 19.5); p.closePath();
                g.fill(p);
            }
            case SEARCH -> {
                g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Ellipse2D.Double(3.5, 3.5, 12.5, 12.5));
                g.draw(new java.awt.geom.Line2D.Double(14, 14, 20.5, 20.5));
            }
            case PENCIL -> {
                Path2D p = new Path2D.Double();
                p.moveTo(3, 21); p.lineTo(4, 16); p.lineTo(15.5, 4.5); p.lineTo(19.5, 8.5); p.lineTo(8, 20); p.closePath();
                g.fill(p);
                Path2D tip = new Path2D.Double();
                tip.moveTo(16.7, 3.3); tip.lineTo(18.3, 1.7); tip.lineTo(22.3, 5.7); tip.lineTo(20.7, 7.3); tip.closePath();
                g.fill(tip);
            }
            case TRASH -> {
                g.fill(new RoundRectangle2D.Double(3.5, 4.5, 17, 2.6, 1, 1));
                g.fill(new RoundRectangle2D.Double(9, 2.2, 6, 3, 1, 1));
                Path2D p = new Path2D.Double();
                p.moveTo(5.5, 8.5); p.lineTo(18.5, 8.5); p.lineTo(17.3, 21.5); p.lineTo(6.7, 21.5); p.closePath();
                g.fill(p);
            }
            case REFRESH -> {
                g.setStroke(stroke);
                g.draw(new java.awt.geom.Arc2D.Double(4, 4, 16, 16, 100, 290, java.awt.geom.Arc2D.OPEN));
                Path2D p = new Path2D.Double();
                p.moveTo(9.2, 1.8); p.lineTo(13.6, 4.6); p.lineTo(9.6, 8); p.closePath();
                g.fill(p);
            }
            case FILE -> {
                Path2D p = new Path2D.Double();
                p.moveTo(5, 2.5); p.lineTo(14, 2.5); p.lineTo(19.5, 8); p.lineTo(19.5, 21.5); p.lineTo(5, 21.5); p.closePath();
                Area a = new Area(p);
                Path2D fold = new Path2D.Double();
                fold.moveTo(13.2, 2.5); fold.lineTo(13.2, 9); fold.lineTo(19.5, 9); fold.lineTo(19.5, 8); fold.lineTo(14, 2.5);
                fold.closePath();
                a.subtract(new Area(fold));
                g.fill(a);
            }
            case CHEVRON_RIGHT -> {
                Path2D p = new Path2D.Double();
                p.moveTo(9, 6); p.lineTo(16, 12); p.lineTo(9, 18); p.closePath();
                g.fill(p);
            }
            case CHEVRON_DOWN -> {
                Path2D p = new Path2D.Double();
                p.moveTo(6, 9); p.lineTo(18, 9); p.lineTo(12, 16); p.closePath();
                g.fill(p);
            }
            case EXTERNAL -> {
                g.setStroke(stroke);
                g.drawLine(7, 17, 17, 7);
                g.drawLine(9, 7, 17, 7);
                g.drawLine(17, 7, 17, 15);
            }
        }
        g.dispose();
    }
}
