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

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * The texture being edited in the skin editor. Always stored as a 64x64 ARGB image, with legacy 64x32 skins converted
 * the same way Minecraft does.
 */
public class SkinModel {
    public static final int SIZE = 64;
    private static final int MAX_UNDO = 200;

    private final BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
    private final Deque<int[]> undo = new ArrayDeque<>();
    private final Deque<int[]> redo = new ArrayDeque<>();
    private final List<Runnable> listeners = new ArrayList<>();

    private boolean slim;
    private boolean dirty;

    public BufferedImage getImage() {
        return image;
    }

    public boolean isSlim() {
        return slim;
    }

    public void setSlim(boolean slim) {
        if (this.slim != slim) {
            this.slim = slim;
            changed();
        }
    }

    public boolean isDirty() {
        return dirty;
    }

    public void setDirty(boolean dirty) {
        this.dirty = dirty;
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    private void changed() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }

    /**
     * Replaces the texture. Undo history is cleared.
     */
    public void load(BufferedImage source, boolean slim) {
        int[] pixels = toModern(source).getRGB(0, 0, SIZE, SIZE, null, 0, SIZE);
        image.setRGB(0, 0, SIZE, SIZE, pixels, 0, SIZE);
        this.slim = slim;
        undo.clear();
        redo.clear();
        dirty = false;
        changed();
    }

    public void load(File file) throws IOException {
        BufferedImage source = ImageIO.read(file);
        if (source == null) {
            throw new IOException("Not an image: " + file);
        }

        BufferedImage modern = toModern(source);
        load(modern, detectSlim(modern));
    }

    public void save(File file) throws IOException {
        ImageIO.write(image, "png", file);
    }

    public int getPixel(int x, int y) {
        return image.getRGB(x, y);
    }

    /**
     * Call once at the start of every edit (a whole brush stroke counts as one edit) so it can be undone.
     */
    public void beginEdit() {
        undo.push(snapshot());
        if (undo.size() > MAX_UNDO) {
            undo.removeLast();
        }
        redo.clear();
    }

    public boolean setPixel(int x, int y, int argb) {
        if (x < 0 || y < 0 || x >= SIZE || y >= SIZE || image.getRGB(x, y) == argb) {
            return false;
        }

        image.setRGB(x, y, argb);
        dirty = true;
        changed();
        return true;
    }

    /**
     * Flood fills the area of the same colour as (x, y), staying within the given texture region so it never spills
     * onto another face.
     */
    public void fill(int x, int y, int argb, int rx, int ry, int rw, int rh) {
        int target = image.getRGB(x, y);
        if (target == argb) {
            return;
        }

        Deque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[] { x, y });
        while (!stack.isEmpty()) {
            int[] p = stack.pop();
            int px = p[0];
            int py = p[1];
            if (px < rx || py < ry || px >= rx + rw || py >= ry + rh || image.getRGB(px, py) != target) {
                continue;
            }

            image.setRGB(px, py, argb);
            stack.push(new int[] { px + 1, py });
            stack.push(new int[] { px - 1, py });
            stack.push(new int[] { px, py + 1 });
            stack.push(new int[] { px, py - 1 });
        }

        dirty = true;
        changed();
    }

    /**
     * Call at the end of an edit: drops the undo step again if the edit didn't change anything.
     */
    public void endEdit() {
        if (!undo.isEmpty() && java.util.Arrays.equals(undo.peek(), snapshot())) {
            undo.pop();
        }
    }

    /**
     * Grey base layer with an empty second layer.
     */
    public void loadBlank(boolean slim) {
        BufferedImage blank = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        for (SkinParts.Face face : SkinParts.faces(slim)) {
            if (!face.overlay) {
                for (int y = face.texY; y < face.texY + face.rows; y++) {
                    for (int x = face.texX; x < face.texX + face.cols; x++) {
                        blank.setRGB(x, y, 0xFF8A8A8A);
                    }
                }
            }
        }
        load(blank, slim);
    }

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    public boolean canRedo() {
        return !redo.isEmpty();
    }

    public void undo() {
        if (!undo.isEmpty()) {
            redo.push(snapshot());
            restore(undo.pop());
        }
    }

    public void redo() {
        if (!redo.isEmpty()) {
            undo.push(snapshot());
            restore(redo.pop());
        }
    }

    private int[] snapshot() {
        return image.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE);
    }

    private void restore(int[] pixels) {
        image.setRGB(0, 0, SIZE, SIZE, pixels, 0, SIZE);
        dirty = true;
        changed();
    }

    /**
     * Slim (Alex) skins have 3px wide arms, leaving the last 2 columns of the right arm area empty.
     */
    public static boolean detectSlim(BufferedImage image) {
        for (int y = 20; y < 32; y++) {
            for (int x = 54; x < 56; x++) {
                if ((image.getRGB(x, y) >>> 24) != 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Converts any skin image (HD, legacy 64x32) to a 64x64 ARGB image.
     */
    public static BufferedImage toModern(BufferedImage source) {
        int height = source.getHeight() * SIZE / Math.max(1, source.getWidth());
        boolean legacy = height < SIZE;

        BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(source, 0, 0, SIZE, legacy ? 32 : SIZE, null);
        g.dispose();

        if (legacy) {
            // same as Minecraft: build the separate left arm/leg from the mirrored right ones
            copyRect(out, 4, 16, 16, 32, 4, 4);
            copyRect(out, 8, 16, 16, 32, 4, 4);
            copyRect(out, 0, 20, 24, 32, 4, 12);
            copyRect(out, 4, 20, 16, 32, 4, 12);
            copyRect(out, 8, 20, 8, 32, 4, 12);
            copyRect(out, 12, 20, 16, 32, 4, 12);
            copyRect(out, 44, 16, -8, 32, 4, 4);
            copyRect(out, 48, 16, -8, 32, 4, 4);
            copyRect(out, 40, 20, 0, 32, 4, 12);
            copyRect(out, 44, 20, -8, 32, 4, 12);
            copyRect(out, 48, 20, -16, 32, 4, 12);
            copyRect(out, 52, 20, -8, 32, 4, 12);

            // legacy skins often have a fully opaque hat area, which Minecraft ignores
            boolean anyTransparent = false;
            for (int y = 0; y < 16 && !anyTransparent; y++) {
                for (int x = 32; x < 64; x++) {
                    if ((out.getRGB(x, y) >>> 24) < 128) {
                        anyTransparent = true;
                        break;
                    }
                }
            }
            if (!anyTransparent) {
                for (int y = 0; y < 16; y++) {
                    for (int x = 32; x < 64; x++) {
                        out.setRGB(x, y, 0);
                    }
                }
            }
        }

        return out;
    }

    private static void copyRect(BufferedImage img, int x, int y, int dx, int dy, int w, int h) {
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                int argb = img.getRGB(x + i, y + j);
                img.setRGB(x + dx + (w - 1 - i), y + dy + j, argb);
            }
        }
    }
}
