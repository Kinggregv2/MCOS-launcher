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
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Flat view of the whole skin texture, which can also be painted on.
 */
public class SkinTexturePanel extends JPanel {
    private static final int SCALE = 5;
    private static final Color CHECKER_LIGHT = new Color(0x9A9A9A);
    private static final Color CHECKER_DARK = new Color(0x7A7A7A);
    private static final Color UNUSED = new Color(0, 0, 0, 110);
    private static final Color GRID = new Color(0, 0, 0, 35);
    private static final Color FACE_OUTLINE = new Color(0, 0, 0, 120);

    private final SkinModel model;
    private int[] hover;

    public SkinTexturePanel(SkinModel model, SkinViewport.PaintListener listener) {
        this.model = model;
        Dimension size = new Dimension(SkinModel.SIZE * SCALE + 1, SkinModel.SIZE * SCALE + 1);
        setPreferredSize(size);
        setMinimumSize(size);
        setMaximumSize(size);

        MouseAdapter mouse = new MouseAdapter() {
            private boolean painting;

            @Override
            public void mousePressed(MouseEvent e) {
                SkinParts.Face face = faceAt(e);
                if (SwingUtilities.isLeftMouseButton(e) && face != null) {
                    painting = true;
                    listener.strokeStarted(e.getX() / SCALE, e.getY() / SCALE, face);
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                SkinParts.Face face = faceAt(e);
                if (painting && face != null) {
                    listener.strokeContinued(e.getX() / SCALE, e.getY() / SCALE, face);
                }
                updateHover(e, listener);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (painting) {
                    listener.strokeEnded();
                }
                painting = false;
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                updateHover(e, listener);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = null;
                listener.hoverChanged(null);
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private SkinParts.Face faceAt(MouseEvent e) {
        int x = e.getX() / SCALE;
        int y = e.getY() / SCALE;
        if (e.getX() < 0 || e.getY() < 0 || x >= SkinModel.SIZE || y >= SkinModel.SIZE) {
            return null;
        }
        return SkinParts.faceAt(x, y, model.isSlim());
    }

    private void updateHover(MouseEvent e, SkinViewport.PaintListener listener) {
        int[] texel = faceAt(e) == null ? null : new int[] { e.getX() / SCALE, e.getY() / SCALE };
        hover = texel;
        listener.hoverChanged(texel);
        repaint();
    }

    public void setHoverTexel(int[] texel) {
        hover = texel;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        int size = SkinModel.SIZE * SCALE;
        boolean slim = model.isSlim();

        for (int y = 0; y < SkinModel.SIZE * 2; y++) {
            for (int x = 0; x < SkinModel.SIZE * 2; x++) {
                g.setColor(((x + y) & 1) == 0 ? CHECKER_LIGHT : CHECKER_DARK);
                g.fillRect(x * SCALE / 2, y * SCALE / 2, SCALE / 2 + 1, SCALE / 2 + 1);
            }
        }

        g.drawImage(model.getImage(), 0, 0, size, size, null);

        // darken the parts of the texture the model doesn't use
        g.setColor(UNUSED);
        for (int y = 0; y < SkinModel.SIZE; y++) {
            for (int x = 0; x < SkinModel.SIZE; x++) {
                if (SkinParts.faceAt(x, y, slim) == null) {
                    g.fillRect(x * SCALE, y * SCALE, SCALE, SCALE);
                }
            }
        }

        g.setColor(GRID);
        for (int i = 0; i <= SkinModel.SIZE; i++) {
            g.drawLine(i * SCALE, 0, i * SCALE, size);
            g.drawLine(0, i * SCALE, size, i * SCALE);
        }

        g.setColor(FACE_OUTLINE);
        for (SkinParts.Face face : SkinParts.faces(slim)) {
            g.drawRect(face.texX * SCALE, face.texY * SCALE, face.cols * SCALE, face.rows * SCALE);
        }

        if (hover != null) {
            g.setStroke(new BasicStroke(2f));
            g.setColor(Color.WHITE);
            g.drawRect(hover[0] * SCALE, hover[1] * SCALE, SCALE, SCALE);
        }

        g.dispose();
    }
}
