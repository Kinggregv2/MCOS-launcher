/*
 * ATLauncher - https://github.com/ATLauncher/ATLauncher
 * Copyright (C) 2013-2022 ATLauncher
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package com.atlauncher.gui.skineditor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Draws the player model in 3D with plain Java2D and lets the user paint on it.
 *
 * Left drag on the model paints, left drag on the background (or right/middle drag anywhere) rotates and the mouse
 * wheel zooms.
 */
public class SkinViewport extends JPanel {
    private static final Color GRID = new Color(0, 0, 0, 40);
    private static final Color HOVER = new Color(255, 255, 255, 230);
    private static final Color HOVER_SHADOW = new Color(0, 0, 0, 160);

    private final SkinModel model;
    private final PaintListener listener;

    private double yaw = Math.toRadians(-25);
    private double pitch = Math.toRadians(12);
    private double zoom = 1.0;

    private boolean showOverlay = true;
    private boolean editOverlay = false;
    private boolean showGrid = false;
    private final Set<SkinParts.PartId> hiddenParts = EnumSet.noneOf(SkinParts.PartId.class);

    /** Quads in the order they were drawn: the last one containing a point is the one on top. */
    private final List<Quad> pickable = new ArrayList<>();
    private int[] hover;

    public SkinViewport(SkinModel model, PaintListener listener) {
        this.model = model;
        this.listener = listener;

        setPreferredSize(new Dimension(420, 520));
        setOpaque(true);

        MouseAdapter mouse = new MouseAdapter() {
            private int lastX;
            private int lastY;
            private boolean rotating;
            private boolean painting;

            @Override
            public void mousePressed(MouseEvent e) {
                lastX = e.getX();
                lastY = e.getY();
                requestFocusInWindow();

                Quad quad = SwingUtilities.isLeftMouseButton(e) ? pick(e.getX(), e.getY()) : null;
                if (quad != null) {
                    painting = true;
                    listener.strokeStarted(quad.texX, quad.texY, quad.face);
                } else {
                    rotating = true;
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (painting) {
                    Quad quad = pick(e.getX(), e.getY());
                    if (quad != null) {
                        listener.strokeContinued(quad.texX, quad.texY, quad.face);
                    }
                    setHover(quad);
                } else if (rotating) {
                    yaw += (e.getX() - lastX) * 0.012;
                    pitch = Math.max(-1.5, Math.min(1.5, pitch + (e.getY() - lastY) * 0.012));
                    repaint();
                }
                lastX = e.getX();
                lastY = e.getY();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (painting) {
                    listener.strokeEnded();
                }
                painting = false;
                rotating = false;
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                setHover(pick(e.getX(), e.getY()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                setHover(null);
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                zoom = Math.max(0.4, Math.min(5.0, zoom * Math.pow(1.12, -e.getPreciseWheelRotation())));
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    public interface PaintListener {
        void strokeStarted(int x, int y, SkinParts.Face face);

        void strokeContinued(int x, int y, SkinParts.Face face);

        void strokeEnded();

        void hoverChanged(int[] texel);
    }

    private static final class Quad {
        final Path2D.Float path;
        final double depth;
        final int texX;
        final int texY;
        final SkinParts.Face face;
        final Color color;

        Quad(Path2D.Float path, double depth, int texX, int texY, SkinParts.Face face, Color color) {
            this.path = path;
            this.depth = depth;
            this.texX = texX;
            this.texY = texY;
            this.face = face;
            this.color = color;
        }
    }

    public void setShowOverlay(boolean showOverlay) {
        this.showOverlay = showOverlay;
        repaint();
    }

    public void setEditOverlay(boolean editOverlay) {
        this.editOverlay = editOverlay;
        repaint();
    }

    public void setShowGrid(boolean showGrid) {
        this.showGrid = showGrid;
        repaint();
    }

    public void setPartVisible(SkinParts.PartId part, boolean visible) {
        if (visible) {
            hiddenParts.remove(part);
        } else {
            hiddenParts.add(part);
        }
        repaint();
    }

    public void resetView() {
        yaw = Math.toRadians(-25);
        pitch = Math.toRadians(12);
        zoom = 1.0;
        repaint();
    }

    public void turnAround() {
        yaw += Math.PI;
        repaint();
    }

    /**
     * Highlights a texel (also used when hovering the 2D texture view). Pass null to clear.
     */
    public void setHoverTexel(int[] texel) {
        hover = texel;
        repaint();
    }

    private void setHover(Quad quad) {
        int[] texel = quad == null ? null : new int[] { quad.texX, quad.texY };
        if (texel == null ? hover != null : hover == null || hover[0] != texel[0] || hover[1] != texel[1]) {
            hover = texel;
            listener.hoverChanged(texel);
            repaint();
        }
    }

    private Quad pick(int x, int y) {
        for (int i = pickable.size() - 1; i >= 0; i--) {
            Quad quad = pickable.get(i);
            if (quad.path.contains(x, y)) {
                return quad;
            }
        }
        return null;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);

        double scale = zoom * Math.min(getWidth() / 24.0, getHeight() / 40.0);
        double cx = getWidth() / 2.0;
        double cy = getHeight() / 2.0;

        double cosY = Math.cos(yaw);
        double sinY = Math.sin(yaw);
        double cosP = Math.cos(pitch);
        double sinP = Math.sin(pitch);

        List<Quad> quads = new ArrayList<>();
        boolean slim = model.isSlim();

        for (SkinParts.Face face : SkinParts.faces(slim)) {
            if (hiddenParts.contains(face.part)) {
                continue;
            }
            if (face.overlay && !showOverlay && !editOverlay) {
                continue;
            }

            // back face culling: only faces pointing towards the viewer are drawn
            double[] n = rotate(face.normal[0], face.normal[1], face.normal[2], cosY, sinY, cosP, sinP);
            if (n[2] <= 0.0001) {
                continue;
            }

            for (int row = 0; row < face.rows; row++) {
                for (int col = 0; col < face.cols; col++) {
                    int texX = face.texX + col;
                    int texY = face.texY + row;
                    int argb = model.getPixel(texX, texY);

                    Color color;
                    if (face.overlay) {
                        boolean transparent = (argb >>> 24) == 0;
                        if (transparent && !editOverlay) {
                            continue;
                        }
                        color = transparent ? null : new Color(argb, true);
                    } else {
                        // the game ignores transparency on the base layer
                        color = new Color(argb | 0xFF000000);
                    }

                    Path2D.Float path = new Path2D.Float();
                    double depth = 0;
                    for (int corner = 0; corner < 4; corner++) {
                        float c = col + (corner == 1 || corner == 2 ? 1 : 0);
                        float r = row + (corner >= 2 ? 1 : 0);
                        double[] pt = rotate(
                                face.origin[0] + face.colStep[0] * c + face.rowStep[0] * r,
                                face.origin[1] + face.colStep[1] * c + face.rowStep[1] * r - 16,
                                face.origin[2] + face.colStep[2] * c + face.rowStep[2] * r,
                                cosY, sinY, cosP, sinP);
                        float sx = (float) (cx + pt[0] * scale);
                        float sy = (float) (cy - pt[1] * scale);
                        if (corner == 0) {
                            path.moveTo(sx, sy);
                        } else {
                            path.lineTo(sx, sy);
                        }
                        depth += pt[2];
                    }
                    path.closePath();

                    quads.add(new Quad(path, depth / 4, texX, texY, face, color));
                }
            }
        }

        Collections.sort(quads, (a, b) -> Double.compare(a.depth, b.depth));

        pickable.clear();
        Path2D.Float hoverPath = null;
        g.setStroke(new BasicStroke(1f));
        for (Quad quad : quads) {
            if (quad.color != null && (!quad.face.overlay || showOverlay || editOverlay)) {
                g.setColor(quad.color);
                g.fill(quad.path);
                if (showGrid) {
                    g.setColor(GRID);
                    g.draw(quad.path);
                }
            }

            // only the layer being edited can be painted on
            if (quad.face.overlay == editOverlay) {
                pickable.add(quad);
            }

            if (hover != null && hover[0] == quad.texX && hover[1] == quad.texY) {
                hoverPath = quad.path;
            }
        }

        if (hoverPath != null) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(3f));
            g.setColor(HOVER_SHADOW);
            g.draw(hoverPath);
            g.setStroke(new BasicStroke(1.5f));
            g.setColor(HOVER);
            g.draw(hoverPath);
        }

        g.dispose();
    }

    private static double[] rotate(double x, double y, double z, double cosY, double sinY, double cosP,
            double sinP) {
        double x1 = x * cosY + z * sinY;
        double z1 = -x * sinY + z * cosY;
        double y2 = y * cosP - z1 * sinP;
        double z2 = y * sinP + z1 * cosP;
        return new double[] { x1, y2, z2 };
    }
}
