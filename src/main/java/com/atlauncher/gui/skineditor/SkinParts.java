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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The geometry of the player model and how it maps onto the skin texture.
 *
 * Model space is in skin pixels: x points to the viewer's right when looking at the player's front, y up (feet at 0,
 * top of the head at 32) and z towards the viewer.
 */
public final class SkinParts {
    public enum PartId {
        HEAD, BODY, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG
    }

    /**
     * One side of a box, made of cols x rows texels starting at (texX, texY) in the texture.
     */
    public static final class Face {
        public final PartId part;
        public final boolean overlay;
        public final int texX;
        public final int texY;
        public final int cols;
        public final int rows;
        /** Corner of texel (0, 0), then the step for one column and for one row. */
        public final float[] origin;
        public final float[] colStep;
        public final float[] rowStep;
        public final float[] normal;

        Face(PartId part, boolean overlay, int texX, int texY, int cols, int rows, float[] origin, float[] colSpan,
                float[] rowSpan, float[] normal) {
            this.part = part;
            this.overlay = overlay;
            this.texX = texX;
            this.texY = texY;
            this.cols = cols;
            this.rows = rows;
            this.origin = origin;
            this.colStep = new float[] { colSpan[0] / cols, colSpan[1] / cols, colSpan[2] / cols };
            this.rowStep = new float[] { rowSpan[0] / rows, rowSpan[1] / rows, rowSpan[2] / rows };
            this.normal = normal;
        }

        public boolean contains(int x, int y) {
            return x >= texX && y >= texY && x < texX + cols && y < texY + rows;
        }
    }

    private static final List<Face> CLASSIC = Collections.unmodifiableList(build(false));
    private static final List<Face> SLIM = Collections.unmodifiableList(build(true));

    private SkinParts() {
    }

    public static List<Face> faces(boolean slim) {
        return slim ? SLIM : CLASSIC;
    }

    /**
     * @return the face that owns the given texel, or null if that texel isn't used by the model
     */
    public static Face faceAt(int x, int y, boolean slim) {
        for (Face face : faces(slim)) {
            if (face.contains(x, y)) {
                return face;
            }
        }
        return null;
    }

    private static List<Face> build(boolean slim) {
        int arm = slim ? 3 : 4;
        List<Face> faces = new ArrayList<>();

        box(faces, PartId.HEAD, -4, 24, -4, 8, 8, 8, 0, 0, 32, 0, 0.5f);
        box(faces, PartId.BODY, -4, 12, -2, 8, 12, 4, 16, 16, 16, 32, 0.25f);
        box(faces, PartId.RIGHT_ARM, -4 - arm, 12, -2, arm, 12, 4, 40, 16, 40, 32, 0.25f);
        box(faces, PartId.LEFT_ARM, 4, 12, -2, arm, 12, 4, 32, 48, 48, 48, 0.25f);
        box(faces, PartId.RIGHT_LEG, -4, 0, -2, 4, 12, 4, 0, 16, 0, 32, 0.25f);
        box(faces, PartId.LEFT_LEG, 0, 0, -2, 4, 12, 4, 16, 48, 0, 48, 0.25f);

        return faces;
    }

    private static void box(List<Face> faces, PartId part, float x, float y, float z, int w, int h, int d, int u,
            int v, int ou, int ov, float inflate) {
        addBox(faces, part, false, x, y, z, w, h, d, u, v, 0);
        addBox(faces, part, true, x, y, z, w, h, d, ou, ov, inflate);
    }

    private static void addBox(List<Face> faces, PartId part, boolean overlay, float x, float y, float z, int w,
            int h, int d, int u, int v, float e) {
        float x0 = x - e;
        float x1 = x + w + e;
        float y0 = y - e;
        float y1 = y + h + e;
        float z0 = z - e;
        float z1 = z + d + e;
        float sx = x1 - x0;
        float sy = y1 - y0;
        float sz = z1 - z0;

        // front, back, right side (-x), left side (+x), top, bottom, laid out as in every Minecraft skin
        faces.add(new Face(part, overlay, u + d, v + d, w, h, p(x0, y1, z1), p(sx, 0, 0), p(0, -sy, 0),
                p(0, 0, 1)));
        faces.add(new Face(part, overlay, u + d + w + d, v + d, w, h, p(x1, y1, z0), p(-sx, 0, 0), p(0, -sy, 0),
                p(0, 0, -1)));
        faces.add(new Face(part, overlay, u, v + d, d, h, p(x0, y1, z0), p(0, 0, sz), p(0, -sy, 0), p(-1, 0, 0)));
        faces.add(new Face(part, overlay, u + d + w, v + d, d, h, p(x1, y1, z1), p(0, 0, -sz), p(0, -sy, 0),
                p(1, 0, 0)));
        faces.add(new Face(part, overlay, u + d, v, w, d, p(x0, y1, z0), p(sx, 0, 0), p(0, 0, sz), p(0, 1, 0)));
        faces.add(new Face(part, overlay, u + d + w, v, w, d, p(x0, y0, z1), p(sx, 0, 0), p(0, 0, -sz),
                p(0, -1, 0)));
    }

    private static float[] p(float x, float y, float z) {
        return new float[] { x, y, z };
    }
}
